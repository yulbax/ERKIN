package main

import (
	"bufio"
	"encoding/json"
	"errors"
	"io"
	"net"
	"os"
	"path/filepath"
	"sync"
	"time"

	"github.com/yulbax/erkin/mihomocore"
)

type request struct {
	ID       int64    `json:"id"`
	Op       string   `json:"op"`
	Config   string   `json:"config,omitempty"`
	Proxies  string   `json:"proxies,omitempty"`
	Resolved string   `json:"resolved,omitempty"`
	Resolver string   `json:"resolver,omitempty"`
	URL      string   `json:"url,omitempty"`
	Path     string   `json:"path,omitempty"`
	Name     string   `json:"name,omitempty"`
	Key      string   `json:"key,omitempty"`
	Format   string   `json:"format,omitempty"`
	Behavior string   `json:"behavior,omitempty"`
	Timeout  int      `json:"timeout,omitempty"`
	IPv6     bool     `json:"ipv6,omitempty"`
	Running  bool     `json:"runningOnly,omitempty"`
	Port     int      `json:"port,omitempty"`
	Sites    string   `json:"sites,omitempty"`
	Helpers  []string `json:"helpers,omitempty"`
	Ruled    []string `json:"ruled,omitempty"`
}

type response struct {
	ID      int64           `json:"id"`
	Error   string          `json:"error,omitempty"`
	OK      bool            `json:"ok,omitempty"`
	Version string          `json:"version,omitempty"`
	Core    string          `json:"core,omitempty"`
	WorkDir string          `json:"workDir,omitempty"`
	Delays  json.RawMessage `json:"delays,omitempty"`
	Sites   json.RawMessage `json:"sites,omitempty"`
	Table   json.RawMessage `json:"table,omitempty"`
	Up      int64           `json:"up,omitempty"`
	Down    int64           `json:"down,omitempty"`
	Kind    string          `json:"kind,omitempty"`
	Count   int64           `json:"count,omitempty"`
	Codes   string          `json:"codes,omitempty"`
	Log     *logEvent       `json:"log,omitempty"`
	Group   *groupHealth    `json:"group,omitempty"`
	Procs   []hostProcess   `json:"processes,omitempty"`
}

type groupHealth struct {
	Alive int32 `json:"alive"`
	Total int32 `json:"total"`
}

type logEvent struct {
	Level   string `json:"level"`
	Message string `json:"message"`
}

const (
	maxMessageSize = 16 << 20
	idleExit       = 10 * time.Second
)

type server struct {
	engine    engine
	workDir   string
	listener  net.Listener
	protector net.Listener

	ownerMutex sync.Mutex
	owner      io.ReadWriteCloser

	logMutex       sync.Mutex
	logSubscribers map[io.ReadWriteCloser]func(response)

	clientsMutex sync.Mutex
	clients      int
	idle         *time.Timer
}

func listen(socketPath string, workDir string) (*server, error) {
	socketPath, err := filepath.Abs(socketPath)
	if err != nil {
		return nil, err
	}
	s, err := newServer(workDir, protectSocketPath(socketPath))
	if err != nil {
		return nil, err
	}
	s.listener, err = clientListener(s.workDir, socketPath)
	if err != nil {
		_ = s.protector.Close()
		return nil, err
	}
	s.idle = time.AfterFunc(idleExit, s.shutdown)
	return s, nil
}

func newServer(workDir string, protectPath string) (*server, error) {
	workDir, err := filepath.Abs(workDir)
	if err != nil {
		return nil, err
	}
	protectPath, err = filepath.Abs(protectPath)
	if err != nil {
		return nil, err
	}
	if err = os.MkdirAll(workDir, 0o755); err != nil {
		return nil, err
	}
	if err = os.Chdir(workDir); err != nil {
		return nil, err
	}
	removeLegacyGeoIP(workDir)
	_ = os.Remove(protectPath)
	protector, err := net.Listen("unix", relativeTo(workDir, protectPath))
	if err != nil {
		return nil, err
	}
	if err = allowClients(protectPath); err != nil {
		_ = protector.Close()
		return nil, err
	}
	s := &server{workDir: workDir, protector: protector, logSubscribers: map[io.ReadWriteCloser]func(response){}}
	mihomocore.SetLogSink(s)
	mihomocore.Init(workDir, filepath.Join(workDir, coreLogName), "")
	return s, nil
}

func clientListener(workDir string, socketPath string) (net.Listener, error) {
	inherited, err := inheritedListener()
	if inherited != nil || err != nil {
		return inherited, err
	}
	_ = os.Remove(socketPath)
	listener, err := net.Listen("unix", relativeTo(workDir, socketPath))
	if err != nil {
		return nil, err
	}
	if err = allowClients(socketPath); err != nil {
		_ = listener.Close()
		return nil, err
	}
	return listener, nil
}

func (s *server) serve() error {
	go s.serveProtect()
	for {
		conn, err := s.listener.Accept()
		if err != nil {
			if errors.Is(err, net.ErrClosed) {
				return nil
			}
			return err
		}
		s.connected()
		go func() {
			s.handle(conn)
			s.disconnected()
		}()
	}
}

func (s *server) serveOne(conn io.ReadWriteCloser) {
	go s.serveProtect()
	s.handle(conn)
	s.shutdown()
}

func (s *server) connected() {
	s.clientsMutex.Lock()
	defer s.clientsMutex.Unlock()
	s.clients++
	s.idle.Stop()
}

func (s *server) disconnected() {
	s.clientsMutex.Lock()
	defer s.clientsMutex.Unlock()
	s.clients--
	if s.clients == 0 {
		s.idle.Reset(idleExit)
	}
}

func (s *server) shutdown() {
	if s.listener != nil {
		_ = s.listener.Close()
	}
	_ = s.protector.Close()
	_ = s.engine.stop()
}

func (s *server) handle(conn io.ReadWriteCloser) {
	defer s.release(conn)
	defer s.unsubscribeLog(conn)
	defer conn.Close()
	var writeMutex sync.Mutex
	reply := func(message response) {
		encoded, err := json.Marshal(message)
		if err != nil {
			return
		}
		writeMutex.Lock()
		defer writeMutex.Unlock()
		_, _ = conn.Write(append(encoded, '\n'))
	}
	scanner := bufio.NewScanner(conn)
	scanner.Buffer(make([]byte, 64<<10), maxMessageSize)
	for scanner.Scan() {
		var message request
		if err := json.Unmarshal(scanner.Bytes(), &message); err != nil {
			reply(response{Error: "bad request: " + err.Error()})
			continue
		}
		if message.Op == "logs" {
			s.subscribeLog(conn, reply)
			reply(response{ID: message.ID, OK: true})
			continue
		}
		go func() { reply(s.dispatch(conn, message)) }()
	}
}

func (s *server) dispatch(conn io.ReadWriteCloser, message request) response {
	result := response{ID: message.ID}
	fail := func(err error) response {
		if err != nil {
			result.Error = err.Error()
		} else {
			result.OK = true
		}
		return result
	}
	switch message.Op {
	case "hello":
		result.Version = version
		result.Core = mihomocore.Version()
		result.WorkDir = s.workDir
		result.OK = true
	case "check":
		return fail(check(message.Config))
	case "start":
		setConnectionOwners(message.Helpers, message.Ruled)
		err := s.engine.start(message.Config, message.Resolved, message.Resolver)
		if err == nil {
			s.claim(conn)
		}
		return fail(err)
	case "reload":
		setConnectionOwners(message.Helpers, message.Ruled)
		return fail(s.engine.reload(message.Config, message.Resolved, message.Resolver))
	case "stop":
		s.claim(nil)
		return fail(s.engine.stop())
	case "clearLog":
		err := os.Truncate(filepath.Join(s.workDir, coreLogName), 0)
		if errors.Is(err, os.ErrNotExist) {
			err = nil
		}
		return fail(err)
	case "urltest":
		delays, err := mihomocore.TestProxies(message.Proxies, message.URL, int32(message.Timeout), message.IPv6, message.Running)
		if err != nil {
			return fail(err)
		}
		result.Delays = json.RawMessage(delays)
		result.OK = true
	case "sites":
		sites, err := mihomocore.TestSites(int32(message.Port), message.Resolver, message.Sites, int32(message.Timeout), message.IPv6)
		if err != nil {
			return fail(err)
		}
		result.Sites = json.RawMessage(sites)
		result.OK = true
	case "rulelist":
		set, err := importRuleList(s.workDir, message.Key, message.Path, message.Format, message.Behavior)
		if err != nil {
			return fail(err)
		}
		result.Kind, result.Count, result.OK = set.Behavior, set.Count, true
	case "geodata":
		installed, err := importGeoData(message.Path, message.Name)
		if err != nil {
			return fail(err)
		}
		result.Codes, result.Count, result.OK = installed.Codes, installed.Count, true
	case "rulelistRemove":
		return fail(removeRuleList(s.workDir, message.Name))
	case "processes":
		result.Procs = hostProcesses(message.Ruled)
		result.OK = true
	case "connections":
		table, err := mihomocore.Connections()
		if err != nil {
			return fail(err)
		}
		result.Table = json.RawMessage(table)
		result.OK = true
	case "traffic":
		result.Up, result.Down, result.OK = s.engine.traffic()
	case "group":
		if health := mihomocore.GroupHealthOf(message.Name, message.URL); health != nil {
			result.Group = &groupHealth{Alive: health.Alive, Total: health.Total}
		}
		result.OK = true
	default:
		result.Error = "unknown op: " + message.Op
	}
	return result
}

func (s *server) Write(level string, message string) {
	s.logMutex.Lock()
	defer s.logMutex.Unlock()
	for _, reply := range s.logSubscribers {
		reply(response{Log: &logEvent{Level: level, Message: message}})
	}
}

func (s *server) subscribeLog(conn io.ReadWriteCloser, reply func(response)) {
	s.logMutex.Lock()
	defer s.logMutex.Unlock()
	s.logSubscribers[conn] = reply
}

func (s *server) unsubscribeLog(conn io.ReadWriteCloser) {
	s.logMutex.Lock()
	defer s.logMutex.Unlock()
	delete(s.logSubscribers, conn)
}

func (s *server) claim(conn io.ReadWriteCloser) {
	s.ownerMutex.Lock()
	defer s.ownerMutex.Unlock()
	s.owner = conn
}

func (s *server) release(conn io.ReadWriteCloser) {
	s.ownerMutex.Lock()
	owned := s.owner == conn
	if owned {
		s.owner = nil
	}
	s.ownerMutex.Unlock()
	if owned {
		_ = s.engine.stop()
	}
}

func relativeTo(base string, path string) string {
	if relative, err := filepath.Rel(base, path); err == nil && len(relative) < len(path) {
		return relative
	}
	return path
}
