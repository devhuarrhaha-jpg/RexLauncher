package main

import (
	"archive/zip"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
)

var (
	safeID = regexp.MustCompile(`^[0-9A-Za-z_.+-]+$`)
)

func versionList() []string {
	um.Lock()
	defer um.Unlock()
	if snaps {
		return allVersions
	}
	return versions
}

func fetchText(u string) (string, error) {
	res, err := http.Get(u)
	if err != nil {
		return "", err
	}
	defer res.Body.Close()
	b, err := io.ReadAll(io.LimitReader(res.Body, 4096))
	if err == nil && res.StatusCode != 200 {
		err = fmt.Errorf("HTTP %d: %s", res.StatusCode, u)
	}
	return strings.TrimSpace(string(b)), err
}

var loadName = map[string]string{"fabric": "Fabric", "quilt": "Quilt", "forge": "Forge", "neoforge": "NeoForge", "": "Vanilla"}

// neoPrefix turns a game version into the start of its NeoForge versions.
func neoPrefix(mc string) string {
	p := strings.Split(mc, ".")
	if p[0] == "1" {
		p = p[1:]
		if len(p) == 1 {
			p = append(p, "0")
		}
	} else if len(p) == 2 {
		p = append(p, "0")
	}
	return strings.Join(p, ".") + "."
}

func forgeURL(in Instance) (string, error) {
	pin := in.Pin
	if in.Loader == "forge" {
		if pin == "" {
			var r struct{ Promos map[string]string }
			if err := get("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json", &r); err != nil {
				return "", err
			}
			if pin = r.Promos[in.Version+"-recommended"]; pin == "" {
				pin = r.Promos[in.Version+"-latest"]
			}
		}
	} else if pin == "" {
		var r struct{ Versions []string }
		if err := get("https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge", &r); err != nil {
			return "", err
		}
		stable := ""
		for _, v := range r.Versions {
			if strings.HasPrefix(v, neoPrefix(in.Version)) {
				pin = v
				if !strings.Contains(v, "-") {
					stable = v
				}
			}
		}
		if stable != "" {
			pin = stable
		}
	}
	// Pin can come from a share code and we run what we download, so keep it boring.
	if !safeID.MatchString(pin) || !safeID.MatchString(in.Version) {
		return "", errors.New(in.Loader + " has no build for " + in.Version)
	}
	if in.Loader == "forge" {
		v := in.Version + "-" + pin
		return "https://maven.minecraftforge.net/net/minecraftforge/forge/" + v + "/forge-" + v + "-installer.jar", nil
	}
	return "https://maven.neoforged.net/releases/net/neoforged/neoforge/" + pin + "/neoforge-" + pin + "-installer.jar", nil
}

// findJava borrows the Java that the official launcher already downloaded.
func findJava() (string, error) {
	bases := []string{
		filepath.Join(os.Getenv("LOCALAPPDATA"), `Packages\Microsoft.4297127D64EC6_8wekyb3d8bbwe\LocalCache\Local\runtime`),
		filepath.Join(os.Getenv("ProgramFiles(x86)"), `Minecraft Launcher\runtime`),
		filepath.Join(mcDir(), "runtime"),
	}
	for _, r := range []string{"java-runtime-epsilon", "java-runtime-delta", "java-runtime-gamma"} {
		for _, b := range bases {
			if m, _ := filepath.Glob(filepath.Join(b, r, "*", r, "bin", "javaw.exe")); len(m) > 0 {
				return m[0], nil
			}
		}
	}
	if p, err := exec.LookPath("javaw"); err == nil {
		return p, nil
	}
	return "", errors.New("no Java found. Play any new Minecraft version once in the official launcher")
}

func installForge(in Instance) (string, error) {
	u, err := forgeURL(in)
	if err != nil {
		return "", err
	}
	if _, err := os.Stat(filepath.Join(mcDir(), "launcher_profiles.json")); err != nil {
		if _, err := os.Stat(filepath.Join(mcDir(), "launcher_profiles_microsoft_store.json")); err != nil {
			return "", errors.New("open the official Minecraft Launcher once, then press Play again")
		}
	}
	sum, err := fetchText(u + ".sha1")
	if err != nil {
		return "", errors.New(in.Loader + " has no installer for " + in.Version)
	}
	if len(sum) != 2*sha1.Size {
		return "", errors.New("bad installer checksum")
	}
	if _, err := hex.DecodeString(sum); err != nil {
		return "", err
	}
	dir := filepath.Join(root, "installers")
	f := File{URL: u, SHA1: sum, Path: filepath.Join(dir, filepath.Base(u))}
	say("Downloading " + in.Loader)
	if err := fetch(f); err != nil {
		return "", err
	}
	z, err := zip.OpenReader(f.Path)
	if err != nil {
		return "", err
	}
	defer z.Close()
	r, err := z.Open("version.json")
	if err != nil {
		return "", errors.New("this " + in.Loader + " version is too old to install automatically")
	}
	var head struct{ ID string }
	err = json.NewDecoder(r).Decode(&head)
	r.Close()
	if err != nil || !safeID.MatchString(head.ID) {
		return "", errors.New("bad installer")
	}
	done := filepath.Join(dir, head.ID+".ok")
	if _, err := os.Stat(done); err == nil {
		if _, err := os.Stat(filepath.Join(mcDir(), "versions", head.ID, head.ID+".json")); err == nil {
			return head.ID, nil
		}
	}
	java, err := findJava()
	if err != nil {
		return "", err
	}
	say("Installing " + in.Loader + ". This can take a few minutes")
	cmd := exec.Command(java, "-jar", f.Path, "--installClient", mcDir())
	cmd.Dir = dir
	if out, err := cmd.CombinedOutput(); err != nil {
		return "", fmt.Errorf("installer failed: %v %s", err, out[max(0, len(out)-200):])
	}
	return head.ID, os.WriteFile(done, nil, 0644)
}

// modrinthInfo looks up which jars in an instance Modrinth knows about.
func modrinthInfo(in Instance, disabled bool) (found map[string]MV) {
	keys := []string{}
	for _, m := range list(modsDir(in)) {
		if !disabled && !strings.HasSuffix(m, ".jar") {
			continue
		}
		if h := hashFile(filepath.Join(modsDir(in), m)); h != "" {
			keys = append(keys, h)
		}
	}
	if len(keys) > 0 {
		body, _ := json.Marshal(M{"hashes": keys, "algorithm": "sha1"})
		if err := post("https://api.modrinth.com/v2/version_files", "application/json", string(body), &found); err != nil {
			say("Error: " + err.Error())
		}
	}
	return
}

// installed lists the projects already in an instance, so nothing gets added twice.
func installed(in Instance) map[string]bool {
	seen := map[string]bool{}
	for _, v := range modrinthInfo(in, true) {
		seen[v.Project] = true
	}
	return seen
}

func boost(in Instance) error {
	if in.Loader == "" {
		return errors.New("FPS boost needs a mod loader, not Vanilla")
	}
	say("Finding performance mods")
	slugs := `["sodium","lithium","ferrite-core","immediatelyfast","entityculling"]`
	if in.Loader == "forge" {
		slugs = `["embeddium","modernfix","ferrite-core","immediatelyfast","entityculling"]`
	}
	var projects []struct{ ID, Slug string }
	if err := get("https://api.modrinth.com/v2/projects?"+url.Values{"ids": {slugs}}.Encode(), &projects); err != nil {
		return err
	}
	seen := installed(in)
	if err := snapshot(in); err != nil {
		return err
	}
	added, skipped := 0, 0
	for _, p := range projects {
		if seen[p.ID] {
			continue
		}
		if err := addMod(in, "mod", p.ID, seen); err != nil {
			skipped++
		} else {
			added++
		}
	}
	say(fmt.Sprintf("Installed %d performance mods, %d had no build for %s", added, skipped, in.Version))
	return nil
}

// importVanilla copies the player's .minecraft, then ports the mods to this version.
func importVanilla(in Instance) error {
	say("Copying your .minecraft")
	parts := []string{"saves", "resourcepacks", "shaderpacks", "options.txt", "servers.dat"}
	if in.Loader != "" {
		parts = append(parts, "mods", "config")
	}
	for _, p := range parts {
		copyTree(filepath.Join(mcDir(), p), filepath.Join(gameDir(in), p))
	}
	hashes, found, err := newer(in, in.Version)
	defer goTo("instance", in.Name)
	if in.Loader == "" || (err != nil && len(list(modsDir(in))) == 0) {
		say("Imported " + in.Name)
		return nil
	}
	if err != nil {
		return err
	}
	for h, name := range hashes {
		if _, ok := found[h]; !ok {
			rename(in, name, false)
		}
	}
	if len(found) == 0 {
		say("Imported " + in.Name + ". No mods had a matching build, so they are off")
		return nil
	}
	return updateMods(in)
}

// loaderVersions lists the loader builds for one Minecraft version, newest first.
func loaderVersions(loader, mc string) (out []string, err error) {
	switch loader {
	case "fabric", "quilt":
		base := "https://meta.fabricmc.net/v2/versions/loader/"
		if loader == "quilt" {
			base = "https://meta.quiltmc.org/v3/versions/loader/"
		}
		var l []struct{ Loader struct{ Version string } }
		err = get(base+url.PathEscape(mc), &l)
		for _, e := range l {
			out = append(out, e.Loader.Version)
		}
	case "neoforge":
		var r struct{ Versions []string }
		err = get("https://maven.neoforged.net/api/maven/versions/releases/net/neoforged/neoforge", &r)
		for _, v := range slices.Backward(r.Versions) {
			if strings.HasPrefix(v, neoPrefix(mc)) {
				out = append(out, v)
			}
		}
	case "forge":
		var r struct{ Promos map[string]string }
		err = get("https://files.minecraftforge.net/net/minecraftforge/forge/promotions_slim.json", &r)
		for _, k := range []string{"-recommended", "-latest"} {
			if v := r.Promos[mc+k]; v != "" && !slices.Contains(out, v) {
				out = append(out, v)
			}
		}
	}
	return
}
