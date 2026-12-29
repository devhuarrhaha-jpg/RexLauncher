package main

import (
	"archive/zip"
	"bytes"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"image"
	"io"
	"os"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"
)

// Everything on screen about an instance's files comes from here, read in the background and cached.

type stamp struct {
	size int64
	at   time.Time
	sum  string
}

var (
	hashes   = map[string]stamp{}
	hashesMu sync.Mutex
)

// hashFile returns a file's SHA-1, remembering it until the file changes. Empty means unreadable.
func hashFile(p string) string {
	i, err := os.Stat(p)
	if err != nil || i.IsDir() {
		return ""
	}
	hashesMu.Lock()
	s, ok := hashes[p]
	hashesMu.Unlock()
	if ok && s.size == i.Size() && s.at.Equal(i.ModTime()) {
		return s.sum
	}
	f, err := os.Open(p)
	if err != nil {
		return ""
	}
	defer f.Close()
	h := sha1.New()
	if _, err := io.Copy(h, f); err != nil {
		return ""
	}
	s = stamp{i.Size(), i.ModTime(), hex.EncodeToString(h.Sum(nil))}
	hashesMu.Lock()
	hashes[p] = s
	hashesMu.Unlock()
	return s.sum
}

// Item is one installed mod, resource pack or shader.
type Item struct {
	Kind, File, Title, Version, Desc, IconKey string
	On                                        bool
	Size                                      int64
}

type World struct {
	Dir, Name, IconKey string
	Last               time.Time
	Size               int64
}

type Backup struct {
	File string
	At   time.Time
	Size int64
}

type Shot struct {
	Path string
	At   time.Time
}

type LogLine struct {
	Level, Text string
}

type Files struct {
	Items   map[string][]Item // by kind
	Worlds  []World
	Backups []Backup
	Shots   []Shot
	Log     []LogLine
	LogAt   time.Time
	Ready   bool
	Undo    bool
}

var (
	filesOf   = map[string]*Files{} // by instance name, guarded by um
	filesAt   = map[string]time.Time{}
	itemCache = map[string]Item{} // by path, size and time, only touched by scanning
	scanning  sync.Mutex
	updatesOf = map[string]map[string]MV{} // instance -> file -> newer build, guarded by um
	updatesAt = map[string]time.Time{}
)

// filesFor returns what is known now and refreshes it when older than two seconds.
func filesFor(in Instance) *Files {
	um.Lock()
	defer um.Unlock()
	f := filesOf[in.Name]
	if f == nil {
		f = &Files{Items: map[string][]Item{}}
		filesOf[in.Name] = f
	}
	if time.Since(filesAt[in.Name]) > 2*time.Second {
		filesAt[in.Name] = time.Now().Add(time.Minute) // no second scan while one runs
		go func() {
			next := scan(in)
			um.Lock()
			filesOf[in.Name], filesAt[in.Name] = next, time.Now()
			um.Unlock()
			redraw()
		}()
	}
	return f
}

func rescan(name string) { um.Lock(); filesAt[name] = time.Time{}; um.Unlock() }

func scan(in Instance) *Files {
	scanning.Lock()
	defer scanning.Unlock()
	f := &Files{Items: map[string][]Item{}, Ready: true}
	for kind, dir := range folders {
		d := filepath.Join(gameDir(in), dir)
		es, _ := os.ReadDir(d)
		for _, e := range es {
			i, err := e.Info()
			if err != nil {
				continue
			}
			name, off := strings.CutSuffix(e.Name(), ".disabled")
			ext := strings.ToLower(filepath.Ext(name))
			if kind == "mod" && (ext != ".jar" || e.IsDir()) || kind != "mod" && !e.IsDir() && ext != ".zip" {
				continue
			}
			p := filepath.Join(d, e.Name())
			key := fmt.Sprint(p, i.Size(), i.ModTime().UnixNano())
			it, ok := itemCache[key]
			if !ok {
				it = describe(p, kind)
				it.File, it.On, it.Size = e.Name(), !off, i.Size()
				itemCache[key] = it
			}
			f.Items[kind] = append(f.Items[kind], it)
		}
		slices.SortFunc(f.Items[kind], func(a, b Item) int {
			return strings.Compare(strings.ToLower(a.Title), strings.ToLower(b.Title))
		})
	}
	saves := filepath.Join(gameDir(in), "saves")
	es, _ := os.ReadDir(saves)
	for _, e := range es {
		p := filepath.Join(saves, e.Name())
		i, err := os.Stat(filepath.Join(p, "level.dat"))
		if err != nil {
			continue
		}
		w := World{Dir: e.Name(), Name: e.Name(), Last: i.ModTime()}
		if b, err := os.ReadFile(filepath.Join(p, "level.dat")); err == nil {
			if m, err := nbtParse(b); err == nil {
				if d, ok := m.get("Data"); ok {
					if d, ok := d.V.(*nbtMap); ok && d.str("LevelName") != "" {
						w.Name = d.str("LevelName")
					}
				}
			}
		}
		if _, err := os.Stat(filepath.Join(p, "icon.png")); err == nil {
			w.IconKey = "file:" + filepath.Join(p, "icon.png")
		}
		filepath.Walk(p, func(_ string, i os.FileInfo, err error) error {
			if err == nil && !i.IsDir() {
				w.Size += i.Size()
			}
			return nil
		})
		f.Worlds = append(f.Worlds, w)
	}
	slices.SortFunc(f.Worlds, func(a, b World) int { return b.Last.Compare(a.Last) })
	for _, n := range list(backupDir(in)) {
		if i, err := os.Stat(filepath.Join(backupDir(in), n)); err == nil && strings.HasSuffix(n, ".zip") {
			f.Backups = append(f.Backups, Backup{n, i.ModTime(), i.Size()})
		}
	}
	slices.SortFunc(f.Backups, func(a, b Backup) int { return b.At.Compare(a.At) })
	shots := filepath.Join(gameDir(in), "screenshots")
	for _, n := range list(shots) {
		if i, err := os.Stat(filepath.Join(shots, n)); err == nil && strings.HasSuffix(strings.ToLower(n), ".png") {
			f.Shots = append(f.Shots, Shot{filepath.Join(shots, n), i.ModTime()})
		}
	}
	slices.SortFunc(f.Shots, func(a, b Shot) int { return b.At.Compare(a.At) })
	f.Log, f.LogAt = readLog(filepath.Join(gameDir(in), "logs", "latest.log"))
	es, _ = os.ReadDir(undoDir(in))
	f.Undo = len(es) > 0
	return f
}

// readLog keeps the newest part of a log, split by severity.
func readLog(p string) (out []LogLine, at time.Time) {
	f, err := os.Open(p)
	if err != nil {
		return
	}
	defer f.Close()
	i, err := f.Stat()
	if err != nil {
		return
	}
	const most = 256 << 10
	if i.Size() > most {
		f.Seek(-most, io.SeekEnd)
	}
	b, _ := io.ReadAll(io.LimitReader(f, most))
	ls := strings.Split(strings.ReplaceAll(strings.ToValidUTF8(string(b), "?"), "\r", ""), "\n")
	if i.Size() > most && len(ls) > 1 {
		ls = ls[1:]
	}
	level := "INFO"
	for _, l := range ls {
		if strings.TrimSpace(l) == "" {
			continue
		}
		if strings.HasPrefix(l, "[") {
			level = "INFO"
			for _, x := range []string{"WARN", "ERROR", "FATAL", "DEBUG"} {
				if strings.Contains(l[:min(len(l), 90)], "/"+x+"]") {
					level = x
				}
			}
			if level == "FATAL" {
				level = "ERROR"
			}
		}
		out = append(out, LogLine{level, strings.ReplaceAll(l, "\t", "    ")})
	}
	return out[max(0, len(out)-1500):], i.ModTime()
}

// describe reads a mod's own name, version and icon out of its file.
func describe(p, kind string) (it Item) {
	base := strings.TrimSuffix(filepath.Base(p), ".disabled")
	it = Item{Kind: kind, Title: strings.TrimSuffix(base, filepath.Ext(base))}
	z, err := zip.OpenReader(p)
	if err != nil {
		if b, err := os.ReadFile(filepath.Join(p, "pack.png")); err == nil {
			it.IconKey = keepIcon(p, b)
		}
		return
	}
	defer z.Close()
	read := func(name string) []byte {
		name = strings.TrimPrefix(name, "/")
		for _, f := range z.File {
			if f.Name == name {
				return readEntry(f)
			}
		}
		return nil
	}
	icon := "pack.png"
	if kind == "mod" {
		icon = ""
		if b := read("fabric.mod.json"); b != nil {
			var m struct {
				Name, Version, Description string
				Icon                       json.RawMessage
			}
			json.Unmarshal(bytes.ReplaceAll(b, []byte("\n"), []byte(" ")), &m)
			if m.Name != "" {
				it.Title = m.Name
			}
			it.Version, it.Desc = m.Version, m.Description
			var sizes map[string]string
			if json.Unmarshal(m.Icon, &icon) != nil && json.Unmarshal(m.Icon, &sizes) == nil {
				for _, v := range sizes {
					icon = v
				}
			}
		} else {
			for _, n := range []string{"META-INF/neoforge.mods.toml", "META-INF/mods.toml"} {
				b := read(n)
				if b == nil {
					continue
				}
				first, _, _ := strings.Cut(string(b), "[[dependencies")
				for _, l := range strings.Split(first, "\n") {
					k, v, _ := strings.Cut(l, "=")
					v = strings.Trim(strings.TrimSpace(v), `"'`)
					switch strings.TrimSpace(k) {
					case "displayName":
						it.Title = v
					case "version":
						if !strings.Contains(v, "${") {
							it.Version = v
						}
					case "logoFile":
						icon = v
					}
				}
				break
			}
		}
	}
	if icon != "" {
		if b := read(icon); b != nil {
			it.IconKey = keepIcon(p, b)
		}
	}
	it.Desc, _, _ = strings.Cut(it.Desc, "\n")
	return
}

// keepIcon stores a small picture that came out of a jar.
func keepIcon(p string, b []byte) string {
	img, _, err := image.Decode(bytes.NewReader(b))
	if err != nil {
		return ""
	}
	key := "jar:" + strings.TrimSuffix(p, ".disabled")
	putPic(key, shrink(img, 96), true)
	return key
}

// setEnabled switches one item on or off.
func setEnabled(in Instance, it Item, on bool) error {
	if it.Kind == "mod" {
		if !closed(in) {
			return errors.New("close the game first")
		}
		if err := snapshot(in); err != nil {
			return err
		}
	}
	d := filepath.Join(gameDir(in), folders[it.Kind])
	base := strings.TrimSuffix(it.File, ".disabled")
	next := base
	if !on {
		next += ".disabled"
	}
	defer rescan(in.Name)
	return os.Rename(filepath.Join(d, it.File), filepath.Join(d, next))
}

func removeItem(in Instance, it Item) error {
	if it.Kind == "mod" {
		if !closed(in) {
			return errors.New("close the game first")
		}
		if err := snapshot(in); err != nil {
			return err
		}
	}
	defer rescan(in.Name)
	defer func() { go refreshHave(in) }()
	return os.RemoveAll(filepath.Join(gameDir(in), folders[it.Kind], it.File))
}

// lookForUpdates fills updatesOf once every ten minutes per instance.
func lookForUpdates(in Instance) {
	if in.Loader == "" {
		return
	}
	um.Lock()
	defer um.Unlock()
	if time.Since(updatesAt[in.Name]) < 10*time.Minute {
		return
	}
	updatesAt[in.Name] = time.Now()
	go func() {
		files, found, err := newer(in, in.Version)
		if err != nil {
			return
		}
		out := map[string]MV{}
		for old, v := range found {
			if f, ok := modFile(v, ""); ok && f.SHA1 != old {
				out[files[old]] = v
			}
		}
		um.Lock()
		updatesOf[in.Name] = out
		um.Unlock()
		redraw()
	}()
}

func forgetUpdates(name string) {
	um.Lock()
	delete(updatesOf, name)
	delete(updatesAt, name)
	um.Unlock()
}

// addFiles takes files the player dropped on the window or picked.
func addFiles(in Instance, paths []string) {
	for _, p := range paths {
		kind := ""
		switch strings.ToLower(filepath.Ext(p)) {
		case ".mrpack":
			kind = "modpack"
		case ".jar":
			kind = "mod"
		case ".zip":
			kind = zipKind(p)
		}
		name := filepath.Base(p)
		switch {
		case kind == "":
			note("error", name+" is not a modpack, mod, resource pack or shader")
		case kind == "modpack":
			job("pack:"+p, "Import "+name, func() error { return importPack(p, "", "") })
		case in.Name == "":
			note("error", "Open an instance first, then drop "+name+" on it")
		case kind == "mod" && in.Loader == "":
			note("error", in.Name+" is Vanilla, so it can't load mods")
		default:
			job("file:"+in.Name+p, "Add "+name, func() error {
				if kind == "mod" {
					if err := snapshot(in); err != nil {
						return err
					}
				}
				defer rescan(in.Name)
				if err := copyFile(p, filepath.Join(gameDir(in), folders[kind], name)); err != nil {
					return err
				}
				say("Added " + name + " to " + in.Name)
				return nil
			})
		}
	}
}

func zipKind(p string) string {
	z, err := zip.OpenReader(p)
	if err != nil {
		return ""
	}
	defer z.Close()
	kind := ""
	for _, f := range z.File {
		switch {
		case f.Name == "modrinth.index.json" || f.Name == "manifest.json":
			return "modpack"
		case f.Name == "pack.mcmeta":
			kind = "resourcepack"
		case strings.HasPrefix(f.Name, "shaders/") && kind == "":
			kind = "shader"
		}
	}
	return kind
}
