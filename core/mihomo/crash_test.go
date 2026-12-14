package mihomocore

import (
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"testing"
)

const crashFileEnv = "MIHOMOCORE_CRASH_FILE"

func TestPanicIsRecordedInTheCrashFile(t *testing.T) {
	if path := os.Getenv(crashFileEnv); path != "" {
		if err := RecordCrashes(path); err != nil {
			t.Fatal(err)
		}
		go panic("boom in a goroutine")
		select {}
	}
	path := filepath.Join(t.TempDir(), "core-crash.txt")
	command := exec.Command(os.Args[0], "-test.run=^TestPanicIsRecordedInTheCrashFile$")
	command.Env = append(os.Environ(), crashFileEnv+"="+path)
	if err := command.Run(); err == nil {
		t.Fatal("the crashing process exited cleanly")
	}
	report, err := os.ReadFile(path)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.HasPrefix(string(report), "panic: boom in a goroutine") || !strings.Contains(string(report), "crash_test.go") {
		t.Fatalf("unexpected report:\n%s", report)
	}
}
