package main

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"errors"
	"io"
	"path/filepath"
	"slices"
	"strings"
)

type meta struct{ IDs, Provides, Needs, Bundled []string }

func readEntry(f *zip.File) []byte {
	r, err := f.Open()
	if err != nil {
		return nil
	}
	defer r.Close()
	b, _ := io.ReadAll(io.LimitReader(r, 64<<20))
	return b
}

// parseTOML reads just the mod ids and required dependencies from a Forge or NeoForge mods.toml.
func parseTOML(s string, neo bool) (ids, needs []string) {
	section, dep, side, need := "", "", "", false
	flush := func() {
		if dep != "" && need && side != "SERVER" {
			needs = append(needs, dep)
		}
		dep, side = "", ""
	}
	for _, l := range strings.Split(s, "\n") {
		l = strings.TrimSpace(l)
		if strings.HasPrefix(l, "[") {
			flush()
			section, need = l, neo
			continue
		}
		k, v, ok := strings.Cut(l, "=")
		if !ok {
			continue
		}
		v, _, _ = strings.Cut(v, "#")
		v = strings.Trim(strings.TrimSpace(v), `"'`)
		switch strings.TrimSpace(k) {
		case "modId":
			if strings.HasPrefix(section, "[[mods") {
				ids = append(ids, v)
			} else if strings.HasPrefix(section, "[[dependencies") {
				dep = v
			}
		case "mandatory":
			need = v == "true"
		case "type":
			need = strings.EqualFold(v, "required")
		case "side":
			side = strings.ToUpper(v)
		}
	}
	flush()
	return
}

// readMeta also looks inside bundled jars, where many libraries hide.
func readMeta(z *zip.Reader, loader string, depth int) (m meta) {
	files := map[string]*zip.File{}
	for _, f := range z.File {
		files[f.Name] = f
		if depth < 3 && strings.HasPrefix(f.Name, "META-INF/") && strings.HasSuffix(f.Name, ".jar") {
			b := readEntry(f)
			if in, err := zip.NewReader(bytes.NewReader(b), int64(len(b))); err == nil {
				n := readMeta(in, loader, depth+1)
				m.Bundled = append(append(append(m.Bundled, n.IDs...), n.Provides...), n.Bundled...)
			}
		}
	}
	if loader == "fabric" || loader == "quilt" {
		if f := files["fabric.mod.json"]; f != nil {
			var j struct {
				ID       string
				Provides []string
				Depends  map[string]json.RawMessage
			}
			if json.Unmarshal(readEntry(f), &j) == nil {
				m.IDs, m.Provides = []string{j.ID}, j.Provides
				for id := range j.Depends {
					m.Needs = append(m.Needs, id)
				}
			}
		}
		return
	}
	f, neo := files["META-INF/neoforge.mods.toml"], loader == "neoforge"
	if f == nil || !neo {
		f, neo = files["META-INF/mods.toml"], false
	}
	if f != nil {
		m.IDs, m.Needs = parseTOML(string(readEntry(f)), neo)
	}
	return
}

func metas(in Instance, jars []string) map[string]meta {
	out := map[string]meta{}
	for _, j := range jars {
		if z, err := zip.OpenReader(filepath.Join(modsDir(in), j)); err == nil {
			out[j] = readMeta(&z.Reader, in.Loader, 0)
			z.Close()
		}
	}
	return out
}

var builtin = []string{"minecraft", "java", "fabricloader", "fabric-loader", "quilt_loader", "quilt_base", "forge", "neoforge", "mixinextras"}

// preflight finds the problems that would stop the game before it even starts.
func preflight(in Instance) (issues []string) {
	if in.Loader == "" {
		return
	}
	var jars []string
	for _, j := range list(modsDir(in)) {
		if strings.HasSuffix(j, ".jar") {
			jars = append(jars, j)
		}
	}
	all := metas(in, jars)
	owner, have := map[string]string{}, map[string]bool{}
	for _, j := range jars {
		m := all[j]
		for _, id := range m.IDs {
			if o := owner[id]; o != "" && o != j {
				issues = append(issues, "Two copies of "+id+": "+o+" and "+j)
			}
			owner[id] = j
		}
		for _, id := range slices.Concat(m.IDs, m.Provides, m.Bundled) {
			have[id] = true
		}
	}
	for _, j := range jars {
		for _, id := range all[j].Needs {
			if !have[id] && !slices.Contains(builtin, id) {
				issues = append(issues, strings.TrimSuffix(j, ".jar")+" needs "+id)
			}
		}
	}
	slices.Sort(issues)
	return
}

// checkedLaunch fetches missing libraries itself and asks about the rest.
func checkedLaunch(in Instance) error {
	// Do not inspect, repair, or mutate an instance while Minecraft is still using it.
	if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) || !closed(in) {
		return errors.New("Minecraft is still running for this instance. Close the game completely before launching or repairing it")
	}
	mu.Lock()
	testing := len(suspects) > 0 && detIn.Name == in.Name
	mu.Unlock()
	if testing {
		return launch(in)
	}
	say("Checking mods")
	issues := preflight(in)
	if len(issues) > 0 {
		have := installed(in)
		if err := snapshot(in); err != nil {
			return err
		}
		for _, v := range modrinthInfo(in, false) {
			for _, d := range v.Dependencies {
				if d.Type == "required" && d.ID != "" && !have[d.ID] {
					if err := addMod(in, "mod", d.ID, have); err != nil {
						say("Error: " + err.Error())
					}
				}
			}
		}
		issues = preflight(in)
	}
	if len(issues) > 0 {
		mu.Lock()
		diagnosis = strings.Join(issues, "\n")
		issuesOf.In, issuesOf.List = in, issues
		mu.Unlock()
		openModal("preflight")
		return nil
	}
	return launch(in)
}
