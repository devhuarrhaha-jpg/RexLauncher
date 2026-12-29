package main

import (
	"crypto/sha256"
	_ "embed"
	"encoding/hex"
	"errors"
	"os"
	"path/filepath"
	"strings"
)

const clientFor = "1.21.11"

// The Rex Client build that shipped with this launcher, so it works offline and without a releases repo.
//
//go:embed assets/client/RexClient.jar
var bundledClient []byte

// installClient puts the newest Rex Client mod from the releases repo into Fabric instances.
// Disabling rexclient.jar in Tools turns this off for that instance.
func installClient(in Instance) {
	dir := modsDir(in)
	if in.Loader != "fabric" || in.Version != clientFor {
		return
	}
	if _, err := os.Stat(filepath.Join(dir, "rexclient.jar.disabled")); err == nil {
		return
	}
	jar := filepath.Join(dir, "rexclient.jar")
	bundled := func() {
		old, _ := os.ReadFile(jar)
		if sha256.Sum256(old) != sha256.Sum256(bundledClient) && len(bundledClient) > 1000 {
			say("Installing Rex Client")
			if err := os.WriteFile(jar+".new", bundledClient, 0644); err == nil {
				err = os.Rename(jar+".new", jar)
				if err != nil {
					note("error", "Rex Client was not installed: "+err.Error())
					return
				}
			}
		}
		needAPI(in)
	}
	if updateRepo == "" {
		bundled()
		return
	}
	var r struct {
		Assets []struct {
			Name, Digest string
			URL          string `json:"browser_download_url"`
		}
	}
	if get("https://api.github.com/repos/"+updateRepo+"/releases/latest", &r) != nil {
		if _, err := os.Stat(jar); err != nil { // offline first run
			bundled()
		}
		return
	}
	for _, a := range r.Assets {
		if a.Name != "RexClient.jar" || !strings.HasPrefix(a.Digest, "sha256:") {
			continue
		}
		f := File{URL: a.URL, Path: jar}
		old, err := os.ReadFile(f.Path)
		sum := sha256.Sum256(old)
		if err != nil || "sha256:"+hex.EncodeToString(sum[:]) != a.Digest {
			say("Installing Rex Client")
			next := File{URL: a.URL, Path: f.Path + ".new"}
			os.Remove(next.Path)
			err := fetch(next)
			if err == nil {
				got, _ := os.ReadFile(next.Path)
				check := sha256.Sum256(got)
				if "sha256:"+hex.EncodeToString(check[:]) != a.Digest {
					err = errors.New("Rex Client download failed its check")
					os.Remove(next.Path)
				} else {
					err = os.Rename(next.Path, f.Path)
				}
			}
			if err != nil {
				say("Error: " + err.Error())
				return
			}
		}
		needAPI(in)
	}
}

// needAPI adds Fabric API, which Rex Client can't run without.
func needAPI(in Instance) {
	for _, m := range list(modsDir(in)) {
		if strings.HasPrefix(strings.ToLower(m), "fabric-api") {
			return
		}
	}
	if err := addMod(in, "mod", "fabric-api", map[string]bool{}); err != nil {
		note("error", "Fabric API: "+err.Error())
	}
}
