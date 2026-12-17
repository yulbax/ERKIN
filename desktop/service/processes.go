package main

type hostProcess struct {
	PID     int    `json:"pid"`
	Parent  int    `json:"ppid"`
	Exe     string `json:"exe,omitempty"`
	Name    string `json:"name"`
	Unit    string `json:"unit,omitempty"`
	Package string `json:"package,omitempty"`
	Owner   string `json:"owner,omitempty"`
	Script  string `json:"-"`
}
