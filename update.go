package main

import (
	"crypto/sha256"
	"encoding/hex"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
)

// Both are set by the GitHub build.
var (
	version    = "dev"
	updateRepo = ""
)

func update() {
	exe, err := os.Executable()
	if err != nil {
		return
	}
	os.Remove(exe + ".old")
	if b, err := os.ReadFile(filepath.Join(filepath.Dir(exe), "repo.txt")); err == nil && updateRepo == "" {
		updateRepo = strings.TrimSpace(string(b))
		version = "local"
	}
	if updateRepo == "" {
		return
	}
	var r struct {
		Tag    string `json:"tag_name"`
		Assets []struct {
			Name, Digest string
			URL          string `json:"browser_download_url"`
		}
	}
	if get("https://api.github.com/repos/"+updateRepo+"/releases/latest", &r) != nil || r.Tag == "" || r.Tag == version {
		return
	}
	for _, a := range r.Assets {
		if a.Name != "RexLauncher.exe" || !strings.HasPrefix(a.Digest, "sha256:") {
			continue
		}
		note("info", "Downloading update "+r.Tag)
		res, err := http.Get(a.URL)
		if err != nil {
			return
		}
		defer res.Body.Close()
		b, err := io.ReadAll(io.LimitReader(res.Body, 100<<20))
		sum := sha256.Sum256(b)
		if err != nil || res.StatusCode != 200 || "sha256:"+hex.EncodeToString(sum[:]) != a.Digest {
			note("error", "Update failed its check and was not installed")
			return
		}
		if os.WriteFile(exe+".new", b, 0755) != nil || os.Rename(exe, exe+".old") != nil {
			note("error", "Can't update: move the launcher to a folder you can write to")
			return
		}
		if os.Rename(exe+".new", exe) != nil {
			os.Rename(exe+".old", exe)
			return
		}
		note("ok", "Updated to "+r.Tag+". Restart the launcher to use it")
	}
}
