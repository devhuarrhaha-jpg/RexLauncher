package main

import (
	"archive/zip"
	"errors"
	"fmt"
	"io"
	"io/fs"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strings"
	"time"
)

var badName = regexp.MustCompile(`[^A-Za-z0-9 _.-]`)

var (
	diagnosis = "No crash seen yet."
	suspects  []string
	detIn     Instance
	tested    []string
	detective = "Finds the one mod that breaks your game by switching off half at a time."
)

func gameDir(in Instance) string { return filepath.Join(root, "instances", in.Name) }

type Hunt struct {
	In               Instance
	Suspects, Tested []string
}

// keep saves the detective run, so closing the launcher can't strand mods switched off. Caller holds mu.
func keep() {
	cfg.Det = Hunt{detIn, suspects, tested}
	save()
}

func resume() {
	if d := cfg.Det; len(d.Suspects) > 0 {
		detIn, suspects, tested = d.In, d.Suspects, d.Tested
		detective = "Still testing. Switched off: " + strings.Join(tested, ", ") + "\nPress Play, then answer here."
	}
}

// removeInstance moves the files to a trash folder, so a new instance with the same name starts clean.
func removeInstance(in Instance) error {
	if !closed(in) {
		return errors.New("close the game first")
	}
	trash := filepath.Join(root, "trash", in.Name+" "+time.Now().Format("20060102-150405"))
	if err := os.MkdirAll(trash, 0755); err != nil {
		return err
	}
	for from, to := range map[string]string{gameDir(in): "game", backupDir(in): "backups"} {
		if err := os.Rename(from, filepath.Join(trash, to)); err != nil && !os.IsNotExist(err) {
			return err
		}
	}
	dropProfile(in.Name)
	mu.Lock()
	if detIn.Name == in.Name {
		suspects, cfg.Det = nil, Hunt{}
	}
	cfg.Instances = slices.DeleteFunc(cfg.Instances, func(x Instance) bool { return x.Name == in.Name })
	save()
	mu.Unlock()
	say(in.Name + " deleted. Its files are in the trash folder inside the data folder")
	return nil
}

// renameInstance moves the game folder and backups along with the name.
func renameInstance(in Instance, name string) error {
	if !closed(in) {
		return errors.New("close the game first")
	}
	next := in
	next.Name = name
	if !strings.EqualFold(in.Name, name) { // only the case changed: same folder on Windows
		if _, err := os.Stat(gameDir(next)); err == nil {
			return errors.New("a folder called " + name + " already exists")
		}
	}
	if err := os.Rename(gameDir(in), gameDir(next)); err != nil && !os.IsNotExist(err) {
		return err
	}
	if err := os.Rename(backupDir(in), backupDir(next)); err != nil && !os.IsNotExist(err) {
		os.Rename(gameDir(next), gameDir(in))
		return err
	}
	dropProfile(in.Name)
	edit(in.Name, func(x *Instance) { x.Name = name })
	mu.Lock()
	if detIn.Name == in.Name {
		detIn.Name = name
		keep()
	}
	mu.Unlock()
	say("Renamed to " + name)
	return nil
}

// duplicate makes a full copy, worlds included.
func duplicateInstance(in Instance) error {
	if inUse(filepath.Join(gameDir(in), "logs", "latest.log")) {
		return errors.New("close the game first")
	}
	next := in
	next.Last, next.Played = 0, 0
	next.Name = freeName(in.Name)
	say("Copying " + in.Name)
	if err := copyTree(gameDir(in), gameDir(next)); err != nil {
		os.RemoveAll(gameDir(next))
		return err
	}
	addInstance(next)
	say("Copied to " + next.Name)
	return nil
}

// freeName finds a name no instance or leftover folder is using.
func freeName(base string) string {
	base = strings.Trim(badName.ReplaceAllString(base, ""), " .")
	if base == "" {
		base = "Instance"
	}
	mu.Lock()
	defer mu.Unlock()
	name := strings.TrimSpace(fmt.Sprintf("%.32s", base))
	for n := 2; ; n++ {
		_, err := os.Stat(gameDir(Instance{Name: name}))
		if find(name).Name == "" && err != nil {
			return name
		}
		name = fmt.Sprintf("%s %d", strings.TrimSpace(fmt.Sprintf("%.27s", base)), n)
	}
}

func addInstance(in Instance) {
	mu.Lock()
	defer mu.Unlock()
	cfg.Instances = append(cfg.Instances, in)
	save()
}

// edit changes one instance and saves.
func edit(name string, f func(*Instance)) {
	mu.Lock()
	defer mu.Unlock()
	for i := range cfg.Instances {
		if cfg.Instances[i].Name == name {
			f(&cfg.Instances[i])
			save()
			return
		}
	}
}

// Crash Doctor
func diagnose(log string) string {
	for _, c := range [][2]string{
		{"OutOfMemoryError", "Out of memory. Give this instance more memory in its Settings tab, or remove heavy mods."},
		{"UnsupportedClassVersionError", "A mod needs a newer Java than this Minecraft version uses. Get the mod build for your version."},
		{"ModResolutionException", "A mod is missing a dependency or is for another version."},
		{"Incompatible mods", "A mod is missing a dependency or is for another version."},
		{"Mixin apply", "Two mods are clashing. Run Mod Detective."},
		{"Pixel format not accelerated", "Graphics driver problem. Update your GPU driver."},
		{"GLFW error 65542", "OpenGL not available. Update your GPU driver."},
	} {
		if !strings.Contains(log, c[0]) {
			continue
		}
		out := c[1]
		n := 0
		for _, l := range strings.Split(log, "\n") {
			if strings.Contains(l, "requires") && n < 4 {
				out += "\n" + strings.TrimSpace(l)
				n++
			}
		}
		return out
	}
	return "No known cause found. Run Mod Detective."
}

// Mod Detective: binary search for a single broken mod.
func rename(in Instance, name string, on bool) {
	p := filepath.Join(gameDir(in), "mods", name)
	if on {
		os.Rename(p+".disabled", p)
	} else {
		os.Rename(p, p+".disabled")
	}
}
func split(in Instance) {
	var jars []string
	for _, m := range list(modsDir(in)) {
		if strings.HasSuffix(m, ".jar") {
			jars = append(jars, m)
		}
	}
	deps := dependents(in, jars)
	// Libraries go last, so the half we switch off never strands a suspect.
	slices.SortStableFunc(suspects, func(a, b string) int { return len(deps[a]) - len(deps[b]) })
	tested = slices.Clone(suspects[:len(suspects)/2])
	for _, m := range slices.Clone(tested) {
		for _, d := range deps[m] {
			if !slices.Contains(tested, d) {
				tested = append(tested, d)
			}
		}
	}
	if !slices.ContainsFunc(suspects, func(m string) bool { return !slices.Contains(tested, m) }) {
		tested = slices.Clone(suspects[:len(suspects)/2]) // circular dependencies
	}
	for _, m := range tested {
		rename(in, m, false)
	}
	testedAt = time.Now()
	detective = "Switched off: " + strings.Join(tested, ", ") + "\nPress Play, then answer here."
	keep()
}
func detectStart(in Instance) {
	suspects = nil
	for _, m := range list(filepath.Join(gameDir(in), "mods")) {
		l := strings.ToLower(m)
		if strings.HasSuffix(l, ".jar") && !strings.HasPrefix(l, "fabric-api") {
			suspects = append(suspects, m)
		}
	}
	if len(suspects) < 2 {
		detective = "Needs at least 2 enabled mods."
		suspects = nil
		return
	}
	detIn = in
	split(in)
}
func detectAnswer(crashes bool) {
	in := detIn
	if len(suspects) == 0 {
		return
	}
	for _, m := range tested {
		rename(in, m, true)
	}
	// Crashes: the culprit was still on. Works: it was one of those switched off.
	suspects = slices.DeleteFunc(suspects, func(m string) bool { return slices.Contains(tested, m) == crashes })
	if len(suspects) == 1 {
		rename(in, suspects[0], false)
		detective = "Culprit: " + suspects[0] + " (now disabled)"
		suspects = nil
		keep()
		return
	}
	split(in)
}

// detectStop switches everything back on and ends the hunt. Caller holds mu.
func detectStop() {
	for _, m := range tested {
		rename(detIn, m, true)
	}
	suspects, tested = nil, nil
	detective = "Stopped. All mods are back on."
	keep()
}

// Time Machine: zip the worlds before every launch, keep the last 5.
func backupDir(in Instance) string { return filepath.Join(root, "backups", in.Name) }
func backup(in Instance) error {
	saves := filepath.Join(gameDir(in), "saves")
	entries, err := os.ReadDir(saves)
	if os.IsNotExist(err) || err == nil && len(entries) == 0 {
		return nil
	}
	if err != nil {
		return err
	}
	say("Backing up worlds")
	if err := os.MkdirAll(backupDir(in), 0755); err != nil {
		return err
	}
	stamp := time.Now().Format("2006-01-02_15-04-05.000000000")
	out := filepath.Join(backupDir(in), stamp+".zip")
	tmp := out + ".tmp"
	_ = os.Remove(tmp)
	f, err := os.OpenFile(tmp, os.O_CREATE|os.O_EXCL|os.O_WRONLY, 0600)
	if err != nil {
		return err
	}
	z := zip.NewWriter(f)
	err = filepath.WalkDir(saves, func(p string, d fs.DirEntry, walkErr error) error {
		if walkErr != nil {
			return walkErr
		}
		if d.IsDir() || d.Name() == "session.lock" {
			return nil
		}
		info, err := d.Info()
		if err != nil {
			return err
		}
		// World folders can contain symlinks. Never follow or archive them.
		if !info.Mode().IsRegular() {
			return nil
		}
		rel, err := filepath.Rel(saves, p)
		if err != nil {
			return err
		}
		w, err := z.Create(filepath.ToSlash(rel))
		if err != nil {
			return err
		}
		r, err := os.Open(p)
		if err != nil {
			return err
		}
		_, copyErr := io.Copy(w, r)
		closeErr := r.Close()
		if copyErr != nil {
			return copyErr
		}
		return closeErr
	})
	if closeErr := z.Close(); err == nil {
		err = closeErr
	}
	if closeErr := f.Close(); err == nil {
		err = closeErr
	}
	if err != nil {
		_ = os.Remove(tmp)
		return err
	}
	if err := os.Rename(tmp, out); err != nil {
		_ = os.Remove(tmp)
		return err
	}
	// Keep the newest five complete archives; temp files never count as backups.
	var archives []string
	for _, name := range list(backupDir(in)) {
		if strings.HasSuffix(strings.ToLower(name), ".zip") {
			archives = append(archives, name)
		}
	}
	for len(archives) > 5 {
		_ = os.Remove(filepath.Join(backupDir(in), archives[0]))
		archives = archives[1:]
	}
	return nil
}

func restore(in Instance, name string) error {
	z, err := zip.OpenReader(filepath.Join(backupDir(in), name))
	if err != nil {
		return err
	}
	defer z.Close()
	saves := filepath.Join(gameDir(in), "saves")
	// If the old worlds can't be moved aside, stop: unpacking over them would mix two worlds.
	if err := os.Rename(saves, saves+"-before-restore-"+time.Now().Format("20060102-150405")); err != nil && !os.IsNotExist(err) {
		return errors.New("your worlds are in use. Close Minecraft, then restore")
	}
	for _, e := range z.File {
		if !filepath.IsLocal(e.Name) {
			continue
		}
		p := filepath.Join(saves, e.Name)
		os.MkdirAll(filepath.Dir(p), 0755)
		r, err := e.Open()
		if err != nil {
			return err
		}
		w, err := os.Create(p)
		if err == nil {
			_, err = io.Copy(w, r)
			w.Close()
		}
		r.Close()
		if err != nil {
			return err
		}
	}
	say("Worlds restored")
	return nil
}
