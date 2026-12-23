package main

import (
	"fmt"
	"io"
	"os"
	"os/exec"
	"path/filepath"
)

const (
	launchdLabel      = "io.github.yulbax.erkin.service"
	launchdTarget     = "system/" + launchdLabel
	launchdSocketName = "Listeners"
	launchdPlistPath  = "/Library/LaunchDaemons/" + launchdLabel + ".plist"
	installDir        = "/Library/PrivilegedHelperTools/erkin-service"
	serviceDir        = "/Library/Application Support/ERKIN Service"
)

const launchdPlist = `<?xml version="1.0" encoding="UTF-8"?>
<!DOCTYPE plist PUBLIC "-//Apple//DTD PLIST 1.0//EN" "http://www.apple.com/DTDs/PropertyList-1.0.dtd">
<plist version="1.0">
<dict>
	<key>Label</key>
	<string>%s</string>
	<key>ProgramArguments</key>
	<array>
		<string>%s</string>
		<string>run</string>
	</array>
	<key>RunAtLoad</key>
	<true/>
	<key>KeepAlive</key>
	<dict>
		<key>SuccessfulExit</key>
		<false/>
	</dict>
	<key>Sockets</key>
	<dict>
		<key>%s</key>
		<dict>
			<key>SockPathName</key>
			<string>%s</string>
			<key>SockPathMode</key>
			<integer>438</integer>
		</dict>
	</dict>
	<key>StandardErrorPath</key>
	<string>%s</string>
</dict>
</plist>
`

var serviceCommands = map[string]func() error{
	"install":   install,
	"uninstall": uninstall,
}

const serviceUsage = " | install | uninstall"

func defaultWorkDir() string { return serviceDir }

func defaultSocketPath() string { return filepath.Join(serviceDir, "erkin.sock") }

func recoverSystem(workDir string) error { return restoreSystemDNS(workDir) }

func install() error {
	self, err := os.Executable()
	if err != nil {
		return err
	}
	_ = launchctl("bootout", launchdTarget)
	for _, dir := range []string{installDir, serviceDir} {
		if err = os.MkdirAll(dir, 0o755); err != nil {
			return err
		}
	}
	target := filepath.Join(installDir, "erkin-service")
	if err = replaceExecutable(self, target); err != nil {
		return err
	}
	plist := fmt.Sprintf(launchdPlist, launchdLabel, target, launchdSocketName, defaultSocketPath(), filepath.Join(serviceDir, "service.log"))
	if err = os.WriteFile(launchdPlistPath, []byte(plist), 0o644); err != nil {
		return err
	}
	_ = launchctl("enable", launchdTarget)
	return launchctl("bootstrap", "system", launchdPlistPath)
}

func uninstall() error {
	_ = launchctl("bootout", launchdTarget)
	if err := restoreSystemDNS(serviceDir); err != nil {
		return err
	}
	for _, path := range []string{launchdPlistPath, installDir, serviceDir} {
		if err := os.RemoveAll(path); err != nil {
			return err
		}
	}
	return nil
}

func replaceExecutable(source string, target string) error {
	input, err := os.Open(source)
	if err != nil {
		return err
	}
	defer input.Close()
	_ = os.Remove(target)
	output, err := os.OpenFile(target, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0o755)
	if err != nil {
		return err
	}
	if _, err = io.Copy(output, input); err != nil {
		_ = output.Close()
		return err
	}
	return output.Close()
}

func launchctl(args ...string) error {
	output, err := exec.Command("launchctl", args...).CombinedOutput()
	if err != nil {
		return fmt.Errorf("launchctl %v: %w: %s", args, err, output)
	}
	return nil
}
