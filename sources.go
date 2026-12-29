package main

import (
	"encoding/json"
	"errors"
	"net/http"
	"net/url"
	"os"
	"path/filepath"
	"slices"
	"strings"
)

// CurseForge needs a free API key from console.curseforge.com.
var (
	cfClass  = map[string]string{"mod": "6", "modpack": "4471", "resourcepack": "12", "shader": "6552"}
	cfLoader = map[string]string{"forge": "1", "fabric": "4", "quilt": "5", "neoforge": "6"}

	have    = map[string]string{} // project ID -> file, guarded by um like haveFor
	haveFor string
)

// fromCurse says whether a host is CurseForge's own, so the key never goes anywhere else.
func fromCurse(host string) bool { return strings.HasSuffix(host, ".forgecdn.net") }

func cfGet(path string, q url.Values, out any) error { return cfCall(path, q, "", out) }

func cfCall(path string, q url.Values, body string, out any) error {
	mu.Lock()
	key := cfg.CFKey
	mu.Unlock()
	if key == "" {
		return errors.New("add your CurseForge key in Settings first")
	}
	req, err := http.NewRequest("GET", "https://api.curseforge.com/v1"+path+"?"+q.Encode(), nil)
	if body != "" {
		req, err = http.NewRequest("POST", "https://api.curseforge.com/v1"+path, strings.NewReader(body))
	}
	if err != nil {
		return err
	}
	req.Header.Set("x-api-key", key)
	req.Header.Set("Content-Type", "application/json")
	return call(req, out)
}

// cfFiles remembers what came from CurseForge: project ID -> path inside the instance.
func cfFiles(in Instance) map[string]string {
	m := map[string]string{}
	b, _ := os.ReadFile(filepath.Join(gameDir(in), "rex-cf.json"))
	json.Unmarshal(b, &m)
	return m
}

func cfRemember(in Instance, add map[string]string) error {
	m := cfFiles(in)
	for id, rel := range add {
		m[id] = rel
	}
	b, _ := json.Marshal(m)
	return os.WriteFile(filepath.Join(gameDir(in), "rex-cf.json"), b, 0644)
}

// duplicate reports whether another enabled jar already provides the same mod.
func duplicate(in Instance, name string) bool {
	var jars []string
	for _, j := range list(modsDir(in)) {
		if strings.HasSuffix(j, ".jar") {
			jars = append(jars, j)
		}
	}
	all := metas(in, jars)
	for j, m := range all {
		if j != name && slices.ContainsFunc(m.IDs, func(id string) bool { return slices.Contains(all[name].IDs, id) }) {
			return true
		}
	}
	return false
}

func cfAdd(in Instance, kind, id string, seen map[string]bool) error {
	if seen[id] {
		return nil
	}
	seen[id] = true
	q := url.Values{"gameVersion": {in.Version}, "pageSize": {"20"}}
	if kind == "mod" {
		q.Set("modLoaderType", cfLoader[in.Loader])
	}
	var r struct{ Data []cfFile }
	if err := cfGet("/mods/"+url.PathEscape(id)+"/files", q, &r); err != nil {
		return err
	}
	if len(r.Data) == 0 {
		return errors.New("no compatible build on CurseForge")
	}
	x := r.Data[0]
	for _, y := range r.Data {
		if y.ID > x.ID {
			x = y
		}
	}
	return cfAddFile(in, kind, id, x, seen)
}

type cfFile struct {
	ID, ModID                                    int
	DisplayName, FileName, DownloadURL, FileDate string
	ReleaseType, DownloadCount                   int
	GameVersions                                 []string
	Hashes                                       []struct {
		Value string
		Algo  int
	}
	Dependencies []struct{ ModID, RelationType int }
}

// cfAddFile installs one exact CurseForge file and whatever it needs.
func cfAddFile(in Instance, kind, id string, x cfFile, seen map[string]bool) error {
	seen[id] = true
	if x.DownloadURL == "" {
		return errors.New("the author of " + x.FileName + " only allows downloads from the CurseForge website")
	}
	rel := filepath.Join(folders[kind], filepath.Base(x.FileName))
	f := File{URL: x.DownloadURL, Path: filepath.Join(gameDir(in), rel)}
	for _, h := range x.Hashes {
		if h.Algo == 1 {
			f.SHA1 = h.Value
		}
	}
	_, statErr := os.Stat(f.Path)
	say("Downloading " + x.FileName)
	if err := fetch(f); err != nil {
		return err
	}
	if kind == "mod" && statErr != nil && duplicate(in, filepath.Base(rel)) {
		return os.Remove(f.Path) // already there from another source
	}
	if err := cfRemember(in, map[string]string{id: rel}); err != nil {
		return err
	}
	for _, d := range x.Dependencies {
		if d.RelationType == 3 {
			if err := cfAdd(in, "mod", itoa(d.ModID), seen); err != nil {
				return err
			}
		}
	}
	return nil
}

// refreshHave works out what the instance already contains.
func refreshHave(in Instance) {
	found, paths := map[string]string{}, map[string]string{}
	var keys []string
	if in.Name != "" {
		for _, dir := range folders {
			for _, n := range list(filepath.Join(gameDir(in), dir)) {
				p := filepath.Join(gameDir(in), dir, n)
				if k := hashFile(p); k != "" {
					paths[k], keys = p, append(keys, k)
				}
			}
		}
		if len(keys) > 0 {
			body, _ := json.Marshal(M{"hashes": keys, "algorithm": "sha1"})
			var r map[string]MV
			if post("https://api.modrinth.com/v2/version_files", "application/json", string(body), &r) == nil {
				for h, v := range r {
					found[v.Project] = paths[h]
				}
			}
		}
		for id, rel := range cfFiles(in) {
			p := filepath.Join(gameDir(in), rel)
			for _, c := range []string{p, p + ".disabled"} {
				if _, err := os.Stat(c); err == nil {
					found["cf:"+id] = c
				}
			}
		}
	}
	um.Lock()
	have, haveFor = found, in.Name
	um.Unlock()
}
