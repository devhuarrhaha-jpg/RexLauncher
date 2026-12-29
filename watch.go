package main

import (
	"archive/zip"
	"encoding/json"
	"io"
	"os"
	"path"
	"path/filepath"
	"slices"
	"strings"
	"time"
)

// The launcher watches the game folders, so crashes are read without anyone asking.
var testedAt time.Time // when Mod Detective last switched mods, guarded by mu

// blame ranks the mods whose code shows up in a crash.
func blame(in Instance, report string) []string {
	trace, _, _ := strings.Cut(report, "-- System Details --")
	score := map[string]int{}
	for _, j := range list(modsDir(in)) {
		if !strings.HasSuffix(j, ".jar") || strings.HasPrefix(j, "fabric-api") {
			continue
		}
		z, err := zip.OpenReader(filepath.Join(modsDir(in), j))
		if err != nil {
			continue
		}
		pkgs := map[string]bool{}
		for _, e := range z.File {
			if e.Name == "fabric.mod.json" {
				var m struct{ ID string }
				if r, err := e.Open(); err == nil {
					b, _ := io.ReadAll(r)
					r.Close()
					if json.Unmarshal(b, &m) == nil && m.ID != "" {
						score[j] += 10*strings.Count(report, "from mod "+m.ID) + 3*strings.Count(trace, "$"+m.ID+"$")
					}
				}
			}
			p := strings.Split(path.Dir(e.Name), "/")
			if strings.HasSuffix(e.Name, ".class") && len(p) >= 3 && p[0] != "META-INF" {
				k := strings.Join(p[:3], ".") + "."
				if !strings.HasPrefix(k, "net.minecraft.") && !strings.HasPrefix(k, "com.mojang.") && !strings.HasPrefix(k, "org.spongepowered.") {
					pkgs[k] = true
				}
			}
		}
		z.Close()
		for k := range pkgs {
			score[j] += strings.Count(trace, k)
		}
	}
	var out []string
	for j, n := range score {
		if n > 0 {
			out = append(out, j)
		}
	}
	slices.SortFunc(out, func(a, b string) int {
		if d := score[b] - score[a]; d != 0 {
			return d
		}
		return strings.Compare(a, b)
	})
	return out[:min(2, len(out))]
}

// closed reports whether the game has let go of its jars (Windows locks open files).
func closed(in Instance) bool {
	for _, j := range list(modsDir(in)) {
		if strings.HasSuffix(j, ".jar") {
			p := filepath.Join(modsDir(in), j)
			if os.Rename(p, p+".probe") != nil {
				return false
			}
			os.Rename(p+".probe", p)
		}
	}
	return true
}

func newest(dir string) (file string, at time.Time) {
	for _, n := range list(dir) {
		if i, err := os.Stat(filepath.Join(dir, n)); err == nil && i.ModTime().After(at) {
			file, at = filepath.Join(dir, n), i.ModTime()
		}
	}
	return
}

// verdict looks at what happened in a game run after the given time.
func verdict(in Instance, after time.Time) (crashed, clean bool, report string) {
	if f, at := newest(filepath.Join(gameDir(in), "crash-reports")); at.After(after) {
		b, _ := os.ReadFile(f)
		return true, false, string(b)
	}
	p := filepath.Join(gameDir(in), "logs", "latest.log")
	i, err := os.Stat(p)
	if err != nil || !i.ModTime().After(after) {
		return
	}
	b, _ := os.ReadFile(p)
	s := string(b)
	if strings.Contains(s, "Incompatible mods found") || strings.Contains(s, "Failed to start the minecraft") {
		return true, false, s
	}
	return false, strings.Contains(s, "Stopping!"), s
}

func watch() {
	seen := map[string]time.Time{}
	start := time.Now()
	for range time.Tick(3 * time.Second) {
		mu.Lock()
		all, working := slices.Clone(cfg.Instances), busy
		mu.Unlock()
		track(all)
		for _, in := range all {
			if working {
				break
			}
			after := seen[in.Name]
			if after.IsZero() {
				after = start
			}
			mu.Lock()
			testing := len(suspects) > 0 && detIn.Name == in.Name
			if testing && testedAt.After(after) {
				after = testedAt
			}
			mu.Unlock()
			crashed, clean, report := verdict(in, after)
			if !crashed && !(clean && testing) || !closed(in) {
				continue
			}
			seen[in.Name] = time.Now()
			msg := ""
			if crashed {
				msg = diagnose(report)
				if b := blame(in, report); len(b) > 0 {
					msg = "Likely mod: " + strings.Join(b, ", ") + "\n" + msg
				}
			}
			mu.Lock()
			if testing {
				detectAnswer(crashed)
				msg = detective
			} else {
				diagnosis = msg
			}
			mu.Unlock()
			if crashed {
				note("error", in.Name+" crashed. "+msg)
			} else {
				note("info", "Mod Detective: "+msg)
			}
		}
	}
}

var running = map[string]bool{} // instances whose game is open, guarded by mu

// track counts play time: Minecraft holds latest.log open while it runs.
func track(all []Instance) {
	open := map[string]bool{}
	for _, in := range all {
		if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) {
			open[in.Name] = true
		}
	}
	mu.Lock()
	defer mu.Unlock()
	running = open
	if len(open) == 0 {
		return
	}
	if cfg.Days == nil {
		cfg.Days = map[string]int{}
	}
	cfg.Days[time.Now().Format("2006-01-02")] += 3
	for i := range cfg.Instances {
		if open[cfg.Instances[i].Name] {
			cfg.Instances[i].Played += 3
		}
	}
	save()
}

func isRunning(name string) bool { mu.Lock(); defer mu.Unlock(); return running[name] }
