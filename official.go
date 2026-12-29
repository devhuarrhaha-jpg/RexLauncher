package main

import (
	"bytes"
	"encoding/json"
	"errors"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"strings"
	"time"
)

// Sign-in and game startup are handled by the official Minecraft Launcher.
// Rex Launcher adds each instance to it as a profile with its own folder.

const gcFlags = "-XX:+UnlockExperimentalVMOptions -XX:+UseG1GC -XX:G1NewSizePercent=20 -XX:G1ReservePercent=20 -XX:MaxGCPauseMillis=50 -XX:G1HeapRegionSize=32M"

func mcDir() string {
	base, _ := os.UserConfigDir()
	return filepath.Join(base, ".minecraft")
}

func installLoader(in Instance) (string, error) {
	if in.Loader == "" {
		return in.Version, nil
	}
	if in.Loader == "forge" || in.Loader == "neoforge" {
		return installForge(in)
	}
	base := "https://meta.fabricmc.net/v2/versions/loader/" + url.PathEscape(in.Version)
	if in.Loader == "quilt" {
		base = "https://meta.quiltmc.org/v3/versions/loader/" + url.PathEscape(in.Version)
	}
	if in.Pin == "" {
		var l []struct{ Loader struct{ Version string } }
		if err := get(base, &l); err != nil || len(l) == 0 {
			return "", errors.New(in.Loader + " has no loader for " + in.Version)
		}
		in.Pin = l[0].Loader.Version
		for _, e := range l {
			if !strings.Contains(e.Loader.Version, "-") {
				in.Pin = e.Loader.Version
				break
			}
		}
	}
	var profile json.RawMessage
	if err := get(base+"/"+url.PathEscape(in.Pin)+"/profile/json", &profile); err != nil {
		return "", err
	}
	var head struct{ ID string }
	if err := json.Unmarshal(profile, &head); err != nil || head.ID == "" || head.ID != filepath.Base(head.ID) {
		return "", errors.New("bad loader profile")
	}
	dir := filepath.Join(mcDir(), "versions", head.ID)
	if err := os.MkdirAll(dir, 0755); err != nil {
		return "", err
	}
	jar := filepath.Join(dir, head.ID+".jar")
	if _, err := os.Stat(jar); err != nil {
		os.WriteFile(jar, nil, 0644)
	}
	return head.ID, os.WriteFile(filepath.Join(dir, head.ID+".json"), profile, 0644)
}

func addProfile(in Instance, versionID string) error {
	found := false
	for _, name := range []string{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"} {
		p := filepath.Join(mcDir(), name)
		b, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		var doc M
		d := json.NewDecoder(bytes.NewReader(b))
		d.UseNumber()
		if err := d.Decode(&doc); err != nil {
			return err
		}
		profiles, _ := doc["profiles"].(map[string]any)
		if profiles == nil {
			profiles = M{}
			doc["profiles"] = profiles
		}
		now := time.Now().UTC().Format("2006-01-02T15:04:05.000Z")
		profiles["rex-"+in.Name] = M{"name": "Rex: " + in.Name, "type": "custom", "icon": "Grass", "created": now, "lastUsed": now,
			"lastVersionId": versionID, "gameDir": gameDir(in), "javaArgs": strings.TrimSpace("-Xmx" + itoa(in.RAM) + "M " + gcFlags + boostFlags(in) + " " + in.Args)}
		out, err := json.MarshalIndent(doc, "", "  ")
		if err != nil {
			return err
		}
		if err := os.WriteFile(p+".tmp", out, 0600); err != nil {
			return err
		}
		if err := os.Rename(p+".tmp", p); err != nil {
			return err
		}
		found = true
	}
	if !found {
		return errors.New("open the official Minecraft Launcher once, close it, then press Play again")
	}
	return nil
}

// dropProfile removes an instance's old entry from the official launcher.
func dropProfile(name string) {
	for _, file := range []string{"launcher_profiles.json", "launcher_profiles_microsoft_store.json"} {
		p := filepath.Join(mcDir(), file)
		b, err := os.ReadFile(p)
		if err != nil {
			continue
		}
		var doc M
		d := json.NewDecoder(bytes.NewReader(b))
		d.UseNumber()
		if d.Decode(&doc) != nil {
			continue
		}
		profiles, _ := doc["profiles"].(map[string]any)
		if _, ok := profiles["rex-"+name]; !ok {
			continue
		}
		delete(profiles, "rex-"+name)
		if out, err := json.MarshalIndent(doc, "", "  "); err == nil && os.WriteFile(p+".tmp", out, 0600) == nil {
			os.Rename(p+".tmp", p)
		}
	}
}

func openOfficial() {
	for _, env := range []string{"ProgramFiles(x86)", "ProgramFiles"} {
		exe := filepath.Join(os.Getenv(env), "Minecraft Launcher", "MinecraftLauncher.exe")
		if _, err := os.Stat(exe); err == nil && exec.Command(exe).Start() == nil {
			return
		}
	}
	exec.Command("explorer", `shell:AppsFolder\Microsoft.4297127D64EC6_8wekyb3d8bbwe!Minecraft`).Start()
}

func launch(in Instance) error {
	if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) || !closed(in) {
		return errors.New("Minecraft is still running for this instance. Close the game completely before launching or repairing it")
	}
	say("Setting up " + in.Name)
	id, err := installLoader(in)
	if err != nil {
		return err
	}
	if err := backup(in); err != nil {
		return err
	}
	if err := os.MkdirAll(modsDir(in), 0755); err != nil {
		return err
	}
	installClient(in)
	if in.Boost {
		if err := tune(in); err != nil {
			note("error", "Ultra Boost options: "+err.Error())
		}
	}
	if in.Server != "" {
		if err := addServer(in, in.Server, in.Server); err != nil {
			note("error", err.Error())
		}
	}
	if err := addProfile(in, id); err != nil {
		return err
	}
	mu.Lock()
	for i := range cfg.Instances {
		if cfg.Instances[i].Name == in.Name {
			cfg.Instances[i].Last = time.Now().Unix()
		}
	}
	save()
	mu.Unlock()
	openOfficial()
	say("Ready. Pick the profile \"Rex: " + in.Name + "\" in the Minecraft Launcher and press Play there")
	return nil
}
