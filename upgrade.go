package main

import (
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"os"
	"path/filepath"
	"slices"
	"strings"
)

// Version Scout: see which mods exist for another Minecraft version, then build an upgraded copy.
type scoutResult struct {
	From, Target string
	Ready        []MV
	Missing      []string
}

var (
	scout scoutResult // guarded by mu
)

// newer asks Modrinth for the latest build of every enabled mod for one game version.
func newer(in Instance, version string) (hashes map[string]string, found map[string]MV, err error) {
	hashes, found = map[string]string{}, map[string]MV{}
	var keys []string
	for _, m := range list(modsDir(in)) {
		if !strings.HasSuffix(m, ".jar") || m == "rexclient.jar" {
			continue
		}
		k := hashFile(filepath.Join(modsDir(in), m))
		if k == "" {
			return nil, nil, errors.New("can't read " + m)
		}
		hashes[k], keys = m, append(keys, k)
	}
	if len(keys) == 0 {
		return nil, nil, errors.New("no enabled mods to check")
	}
	loaders := []string{in.Loader}
	if in.Loader == "quilt" {
		loaders = append(loaders, "fabric")
	}
	body, _ := json.Marshal(M{"hashes": keys, "algorithm": "sha1", "loaders": loaders, "game_versions": []string{version}})
	err = post("https://api.modrinth.com/v2/version_files/update", "application/json", string(body), &found)
	return
}

func modFile(v MV, dir string) (File, bool) {
	if len(v.Files) == 0 {
		return File{}, false
	}
	x := v.Files[0]
	for _, y := range v.Files {
		if y.Primary {
			x = y
		}
	}
	return File{x.URL, x.Hashes.SHA1, filepath.Join(dir, filepath.Base(x.Filename))}, true
}

// updateMods updates every enabled mod, or only the named files.
func updateMods(in Instance, only ...string) error {
	say("Checking for mod updates")
	if !closed(in) {
		return errors.New("close the game first")
	}
	hashes, found, err := newer(in, in.Version)
	if err != nil {
		return err
	}
	if err := snapshot(in); err != nil {
		return err
	}
	n := 0
	for old, v := range found {
		f, ok := modFile(v, modsDir(in))
		if !ok || f.SHA1 == old || len(only) > 0 && !slices.Contains(only, hashes[old]) {
			continue
		}
		say("Updating " + hashes[old])
		if err := fetch(f); err != nil {
			return err
		}
		if filepath.Base(f.Path) != hashes[old] {
			if err := os.Remove(filepath.Join(modsDir(in), hashes[old])); err != nil {
				return err
			}
		}
		n++
	}
	forgetUpdates(in.Name)
	switch n {
	case 0:
		say("Everything is up to date")
	case 1:
		say("1 mod updated")
	default:
		say(fmt.Sprintf("%d mods updated", n))
	}
	return nil
}

func scoutVersion(in Instance, target string) error {
	say("Scouting " + target)
	hashes, found, err := newer(in, target)
	if err != nil {
		return err
	}
	r := scoutResult{From: in.Name, Target: target}
	for h, name := range hashes {
		if v, ok := found[h]; ok {
			r.Ready = append(r.Ready, v)
		} else {
			r.Missing = append(r.Missing, name)
		}
	}
	slices.Sort(r.Missing)
	mu.Lock()
	scout = r
	mu.Unlock()
	say(fmt.Sprintf("%d of %d mods are ready for %s", len(r.Ready), len(hashes), target))
	return nil
}

// upgradeCopy leaves the original alone. Worlds are not copied, they can't be downgraded again.
func upgradeCopy(in Instance, r scoutResult) error {
	next := in
	next.Version, next.Pin, next.Last, next.Played = r.Target, "", 0, 0
	next.Name = freeName(fmt.Sprintf("%.18s %s", in.Name, r.Target))
	var fs []File
	have := map[string]bool{}
	for _, v := range r.Ready {
		if f, ok := modFile(v, modsDir(next)); ok {
			fs, have[v.Project] = append(fs, f), true
		}
	}
	if err := fetchAll("Upgrading", fs); err != nil {
		return err
	}
	for _, v := range r.Ready {
		for _, d := range v.Dependencies {
			if d.Type == "required" && d.ID != "" && !have[d.ID] {
				if err := addMod(next, "mod", d.ID, have); err != nil {
					return err
				}
			}
		}
	}
	for _, p := range []string{"config", "resourcepacks", "options.txt", "servers.dat"} {
		copyTree(filepath.Join(gameDir(in), p), filepath.Join(gameDir(next), p))
	}
	addInstance(next)
	goTo("instance", next.Name)
	say("Made " + next.Name)
	return nil
}

func copyTree(from, to string) error {
	return filepath.Walk(from, func(p string, i os.FileInfo, err error) error {
		if err != nil {
			if os.IsNotExist(err) {
				return nil
			}
			return err
		}
		if !i.Mode().IsRegular() {
			return nil
		}
		if taskCtx().Err() != nil {
			return errCancelled
		}
		rel, _ := filepath.Rel(from, p)
		return copyFile(p, filepath.Join(to, rel))
	})
}

func copyFile(from, to string) error {
	if err := os.MkdirAll(filepath.Dir(to), 0755); err != nil {
		return err
	}
	src, err := os.Open(from)
	if err != nil {
		return err
	}
	defer src.Close()
	dst, err := os.Create(to)
	if err != nil {
		return err
	}
	_, err = io.Copy(dst, src)
	if e := dst.Close(); err == nil {
		err = e
	}
	return err
}

// dependents maps each jar to every jar that needs it, directly or not.
func dependents(in Instance, jars []string) map[string][]string {
	owner, mods := map[string]string{}, metas(in, jars)
	for j, m := range mods {
		for _, id := range slices.Concat(m.IDs, m.Provides, m.Bundled) {
			owner[id] = j
		}
	}
	for j, m := range mods { // a jar's own id beats a bundled copy elsewhere
		for _, id := range m.IDs {
			owner[id] = j
		}
	}
	direct := map[string][]string{}
	for j, m := range mods {
		for _, id := range m.Needs {
			if o := owner[id]; o != "" && o != j {
				direct[o] = append(direct[o], j)
			}
		}
	}
	all := map[string][]string{}
	for _, j := range jars {
		seen := map[string]bool{j: true}
		for q := []string{j}; len(q) > 0; q = q[1:] {
			for _, x := range direct[q[0]] {
				if !seen[x] {
					seen[x] = true
					all[j], q = append(all[j], x), append(q, x)
				}
			}
		}
	}
	return all
}
