package main

import (
	"context"
	"crypto/sha1"
	"encoding/hex"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"sync"
	"time"
)

type M = map[string]any

type Instance struct {
	Name, Version string
	Fabric        bool // old configs
	Loader, Pin   string
	RAM           int
	Server        string
	Played, Last  int64  // seconds played, and when it was last opened
	Look          int    // which generated cover it uses
	Cover         string // or a picture the player picked
	Args          string // extra Java arguments
	Boost         bool   // Ultra Boost is on
}
type Config struct {
	NoAnim, NoNews, NoPacks, Glass bool
	Days                           map[string]int // seconds played per date
	CFKey                          string
	Det                            Hunt // unfinished Mod Detective run
	Theme, Page, Open              string
	Volume                         int
	Instances                      []Instance
}

var (
	root   string
	cfg    Config
	mu     sync.Mutex
	busy   bool
	nameRe = regexp.MustCompile(`^[A-Za-z0-9 _.-]{1,32}$`)
)

func save() {
	b, _ := json.MarshalIndent(cfg, "", " ")
	p := filepath.Join(root, "config.json")
	if os.WriteFile(p+".tmp", b, 0600) == nil {
		os.Rename(p+".tmp", p)
	}
}

func call(req *http.Request, out any) error {
	req.Header.Set("User-Agent", "RexLauncher/"+version)
	ctx, cancel := context.WithTimeout(context.Background(), time.Minute)
	defer cancel()
	res, err := http.DefaultClient.Do(req.WithContext(ctx))
	if err != nil {
		return err
	}
	defer res.Body.Close()
	b, err := io.ReadAll(res.Body)
	if err != nil {
		return err
	}
	jerr := json.Unmarshal(b, out)
	if res.StatusCode >= 300 {
		return fmt.Errorf("%s: HTTP %d %.200s", req.URL.Host, res.StatusCode, b)
	}
	return jerr
}
func init() {
	t := http.DefaultTransport.(*http.Transport).Clone()
	t.ResponseHeaderTimeout, t.MaxIdleConnsPerHost = 30*time.Second, 16
	http.DefaultTransport = t
}

func get(u string, out any) error {
	req, err := http.NewRequest("GET", u, nil)
	if err != nil {
		return err
	}
	return call(req, out)
}

type File struct{ URL, SHA1, Path string }

// stall resets the give-up timer every time data arrives.
type stall struct {
	r io.Reader
	t *time.Timer
}

func (s stall) Read(p []byte) (int, error) {
	s.t.Reset(30 * time.Second)
	n, err := s.r.Read(p)
	netBytes.Add(int64(n))
	return n, err
}

// fetch tries a few times, so one dropped connection doesn't fail a whole modpack.
func fetch(f File) (err error) {
	for try := range 3 {
		if err = download(f); err == nil {
			break
		}
		select {
		case <-taskCtx().Done():
			return errCancelled
		case <-time.After(time.Duration(try+1) * time.Second):
		}
	}
	return
}

func download(f File) error {
	if b, err := os.ReadFile(f.Path); err == nil {
		s := sha1.Sum(b)
		if f.SHA1 == "" || hex.EncodeToString(s[:]) == f.SHA1 {
			return nil
		}
	}
	os.MkdirAll(filepath.Dir(f.Path), 0755)
	ctx, cancel := context.WithCancel(taskCtx())
	defer cancel()
	timer := time.AfterFunc(30*time.Second, cancel)
	defer timer.Stop()
	req, err := http.NewRequestWithContext(ctx, "GET", f.URL, nil)
	if err != nil {
		return err
	}
	if fromCurse(req.URL.Hostname()) { // CurseForge is making its key mandatory for downloads too
		mu.Lock()
		if cfg.CFKey != "" {
			req.Header.Set("x-api-key", cfg.CFKey)
		}
		mu.Unlock()
	}
	res, err := http.DefaultClient.Do(req)
	if err != nil {
		return err
	}
	defer res.Body.Close()
	if res.StatusCode == 401 && fromCurse(req.URL.Hostname()) {
		return errors.New("CurseForge wants an API key for this download. Add yours in Settings")
	}
	if res.StatusCode != 200 {
		return fmt.Errorf("HTTP %d: %s", res.StatusCode, f.URL)
	}
	out, err := os.Create(f.Path + ".tmp")
	if err != nil {
		return err
	}
	defer os.Remove(f.Path + ".tmp")
	h := sha1.New()
	_, err = io.Copy(io.MultiWriter(out, h), stall{res.Body, timer})
	if e := out.Close(); err == nil {
		err = e
	}
	if err != nil {
		return err
	}
	if f.SHA1 != "" && hex.EncodeToString(h.Sum(nil)) != f.SHA1 {
		return errors.New("bad checksum: " + f.URL)
	}
	return os.Rename(f.Path+".tmp", f.Path)
}
func fetchAll(what string, fs []File) (first error) {
	var wg sync.WaitGroup
	var m sync.Mutex
	seen := map[string]bool{}
	fs = slices.DeleteFunc(slices.Clone(fs), func(f File) bool { d := seen[f.Path]; seen[f.Path] = true; return d })
	if len(fs) == 0 {
		return nil
	}
	ctx, done := taskCtx(), 0
	progress(what, 0, len(fs))
	sem := make(chan bool, 16)
	for _, f := range fs {
		sem <- true
		m.Lock()
		stop := first != nil || ctx.Err() != nil
		m.Unlock()
		if stop {
			<-sem
			break
		}
		wg.Add(1)
		go func(f File) {
			defer wg.Done()
			err := fetch(f)
			m.Lock()
			done++
			progress(what, done, len(fs))
			if err != nil && first == nil {
				first = err
			}
			m.Unlock()
			<-sem
		}(f)
	}
	wg.Wait()
	if ctx.Err() != nil {
		return errCancelled
	}
	return
}

func itoa(n int) string { return strconv.Itoa(n) }

func post(u, kind, body string, out any) error {
	req, err := http.NewRequest("POST", u, strings.NewReader(body))
	if err != nil {
		return err
	}
	req.Header.Set("Content-Type", kind)
	return call(req, out)
}

type Manifest struct {
	Versions []struct{ ID, Type, URL, ReleaseTime string }
}

func manifest() (m Manifest, err error) {
	err = get("https://piston-meta.mojang.com/mc/game/version_manifest_v2.json", &m)
	return
}

type MV struct {
	ID      string
	Project string `json:"project_id"`
	Name    string
	Number  string   `json:"version_number"`
	Type    string   `json:"version_type"`
	Date    string   `json:"date_published"`
	Games   []string `json:"game_versions"`
	Loaders []string
	Downs   int    `json:"downloads"`
	Log     string `json:"changelog"`
	Files   []struct {
		URL, Filename string
		Primary       bool
		Hashes        struct{ SHA1 string }
	}
	Dependencies []struct {
		ID   string `json:"project_id"`
		Type string `json:"dependency_type"`
	}
}

// steadiest picks the newest finished release, then the newest beta, then whatever is there.
func steadiest(vs []MV) MV {
	for _, kind := range []string{"release", "beta"} {
		for _, v := range vs { // the site sends newest first
			if v.Type == kind {
				return v
			}
		}
	}
	return vs[0]
}

func latest(id string, q url.Values) (v MV, f File, err error) {
	var vs []MV
	if err = get("https://api.modrinth.com/v2/project/"+url.PathEscape(id)+"/version?"+q.Encode(), &vs); err != nil {
		return
	}
	if len(vs) == 0 {
		err = errors.New("no compatible build")
		return
	}
	v = steadiest(vs)
	if len(v.Files) == 0 {
		err = errors.New("no compatible build")
		return
	}
	x := v.Files[0]
	for _, y := range v.Files {
		if y.Primary {
			x = y
		}
	}
	return v, File{x.URL, x.Hashes.SHA1, filepath.Base(x.Filename)}, nil
}

var folders = map[string]string{"mod": "mods", "resourcepack": "resourcepacks", "shader": "shaderpacks"}

func addMod(in Instance, kind, id string, seen map[string]bool) error {
	if seen[id] || folders[kind] == "" {
		return nil
	}
	seen[id] = true
	q := url.Values{"game_versions": {`["` + in.Version + `"]`}}
	if kind == "mod" {
		q.Set("loaders", `["`+in.Loader+`"]`)
		if in.Loader == "quilt" {
			q.Set("loaders", `["quilt","fabric"]`)
		}
	}
	v, _, err := latest(id, q)
	if err != nil {
		return err
	}
	return addVersion(in, kind, v, seen)
}

// addVersion installs one exact release and whatever it needs.
func addVersion(in Instance, kind string, v MV, seen map[string]bool) error {
	f, ok := modFile(v, filepath.Join(gameDir(in), folders[kind]))
	if !ok {
		return errors.New("that release has no file to download")
	}
	seen[v.Project] = true
	say("Downloading " + filepath.Base(f.Path))
	if err := fetch(f); err != nil {
		return err
	}
	for _, d := range v.Dependencies {
		if d.Type == "required" && d.ID != "" {
			if err := addMod(in, "mod", d.ID, seen); err != nil {
				return err
			}
		}
	}
	return nil
}

// caller holds mu
func find(name string) Instance {
	for _, i := range cfg.Instances {
		if strings.EqualFold(i.Name, name) {
			return i
		}
	}
	return Instance{}
}

func list(dir string) []string {
	out := []string{}
	es, _ := os.ReadDir(dir)
	for _, e := range es {
		if !e.IsDir() {
			out = append(out, e.Name())
		}
	}
	return out
}
