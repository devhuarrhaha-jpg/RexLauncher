package main

import (
	"archive/zip"
	"encoding/json"
	"errors"
	"fmt"
	"html"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"
)

// Hit is one search result from either site.
type Hit struct {
	ID        string `json:"project_id"`
	Kind      string `json:"project_type"`
	Title     string
	Author    string
	Downloads int
	Follows   int
	Desc      string `json:"description"`
	Icon      string `json:"icon_url"`
	Banner    string `json:"featured_gallery"`
	Gallery   []string
	Tags      []string `json:"display_categories"`
	Updated   string   `json:"date_modified"`
	Link      string   `json:"-"`
}

func (h Hit) banner() string {
	if h.Banner == "" && len(h.Gallery) > 0 {
		return h.Gallery[0]
	}
	return h.Banner
}

// Release is one downloadable version of a project.
type Release struct {
	ID, Name, Channel string
	Date              time.Time
	Games, Loaders    []string
	Downloads         int
	Changes           string
	mr                MV
	cf                cfFile
}

// Project is everything the detail page shows.
type Project struct {
	Hit
	Body     []Block
	Pictures []string
	Releases []Release
	Ready    bool
	Err      string
}

type Query struct {
	Kind, Text, Sort, Source string
	For                      string // instance to match, or empty for everything
}

const pageSize = 30

var (
	query     = Query{Kind: "modpack", Sort: "Popular", Source: "Modrinth"} // UI goroutine only
	hits      []Hit                                                         // guarded by um from here
	hitsMore  bool
	hitsErr   string
	searching bool
	searchSeq int
	projects  = map[string]*Project{}
	kinds     = []string{"modpack", "mod", "resourcepack", "shader"}
	kindName  = map[string]string{"modpack": "Modpacks", "mod": "Mods", "resourcepack": "Resource packs", "shader": "Shaders"}
	sorts     = []string{"Popular", "Relevance", "Newest", "Updated"}
)

// search starts a new search, or fetches the next page. Newer searches replace older ones.
func search(more bool) {
	q, in := query, instance(query.For)
	um.Lock()
	if more && (searching || !hitsMore) {
		um.Unlock()
		return
	}
	searchSeq++
	n, from := searchSeq, 0
	searching, hitsErr = true, ""
	if more {
		from = len(hits)
	} else {
		hits, hitsMore = nil, false
	}
	um.Unlock()
	go func() {
		stale := func() bool { um.Lock(); defer um.Unlock(); return n != searchSeq }
		if !more {
			time.Sleep(250 * time.Millisecond) // wait for typing to pause
		}
		if stale() {
			return
		}
		var got []Hit
		var total int
		var err error
		if q.Source == "CurseForge" {
			got, total, err = cfSearch(in, q, from)
		} else {
			got, total, err = mrSearch(in, q, from)
		}
		if stale() {
			return
		}
		um.Lock()
		searching = false
		if err != nil {
			hitsErr = friendly(err.Error())
		} else {
			hits = append(hits, got...)
			hitsMore = len(got) > 0 && len(hits) < total
		}
		um.Unlock()
		redraw()
	}()
}

func mrSearch(in Instance, q Query, from int) ([]Hit, int, error) {
	f := [][]string{{"project_type:" + q.Kind}}
	if q.Kind == "modpack" {
		f = append(f, []string{"categories:fabric", "categories:quilt", "categories:forge", "categories:neoforge"})
	} else if in.Name != "" {
		f = append(f, []string{"versions:" + in.Version})
		if q.Kind == "mod" && in.Loader != "" {
			ls := []string{"categories:" + in.Loader}
			if in.Loader == "quilt" {
				ls = append(ls, "categories:fabric")
			}
			f = append(f, ls)
		}
	}
	b, _ := json.Marshal(f)
	index := map[string]string{"Popular": "downloads", "Relevance": "relevance", "Newest": "newest", "Updated": "updated"}[q.Sort]
	var r struct {
		Hits  []Hit
		Total int `json:"total_hits"`
	}
	err := get("https://api.modrinth.com/v2/search?"+url.Values{"query": {q.Text}, "facets": {string(b)}, "index": {index},
		"offset": {itoa(from)}, "limit": {itoa(pageSize)}}.Encode(), &r)
	for i := range r.Hits {
		r.Hits[i].Link = "https://modrinth.com/" + r.Hits[i].Kind + "/" + r.Hits[i].ID
	}
	return r.Hits, r.Total, err
}

func cfSearch(in Instance, q Query, from int) (out []Hit, total int, err error) {
	sort := map[string]string{"Popular": "6", "Relevance": "1", "Newest": "11", "Updated": "3"}[q.Sort]
	v := url.Values{"gameId": {"432"}, "classId": {cfClass[q.Kind]}, "searchFilter": {q.Text}, "sortField": {sort},
		"sortOrder": {"desc"}, "pageSize": {itoa(pageSize)}, "index": {itoa(from)}}
	if in.Name != "" && q.Kind != "modpack" {
		v.Set("gameVersion", in.Version)
		if q.Kind == "mod" && in.Loader != "" {
			v.Set("modLoaderType", cfLoader[in.Loader])
		}
	}
	var r struct {
		Data []struct {
			ID                          int
			Name, Summary, DateModified string
			DownloadCount               float64
			Logo                        struct{ ThumbnailURL string }
			Links                       struct{ WebsiteURL string }
			Authors                     []struct{ Name string }
			Screenshots                 []struct{ URL string }
			Categories                  []struct{ Name string }
		}
		Pagination struct{ TotalCount int }
	}
	err = cfGet("/mods/search", v, &r)
	for _, m := range r.Data {
		h := Hit{ID: "cf:" + itoa(m.ID), Kind: q.Kind, Title: m.Name, Desc: m.Summary, Downloads: int(m.DownloadCount),
			Icon: m.Logo.ThumbnailURL, Updated: m.DateModified, Link: m.Links.WebsiteURL}
		if len(m.Authors) > 0 {
			h.Author = m.Authors[0].Name
		}
		for _, s := range m.Screenshots {
			h.Gallery = append(h.Gallery, s.URL)
		}
		for _, c := range m.Categories {
			h.Tags = append(h.Tags, c.Name)
		}
		out = append(out, h)
	}
	return out, min(r.Pagination.TotalCount, 10000), err
}

// projectFor returns the detail page for a hit, loading it the first time.
func projectFor(h Hit) *Project {
	um.Lock()
	defer um.Unlock()
	p := projects[h.ID]
	if p == nil {
		p = &Project{Hit: h}
		projects[h.ID] = p
		go loadProject(h)
	}
	return p
}

func loadProject(h Hit) {
	p := &Project{Hit: h, Ready: true}
	var err error
	if id, ok := strings.CutPrefix(h.ID, "cf:"); ok {
		var d struct{ Data string }
		cfGet("/mods/"+id+"/description", url.Values{}, &d)
		p.Body, p.Pictures = blocks(d.Data), h.Gallery
		var r struct{ Data []cfFile }
		err = cfGet("/mods/"+id+"/files", url.Values{"pageSize": {"50"}}, &r)
		for _, f := range r.Data {
			rel := Release{ID: itoa(f.ID), Name: f.DisplayName, Downloads: f.DownloadCount, cf: f,
				Channel: map[int]string{1: "release", 2: "beta", 3: "alpha"}[f.ReleaseType]}
			rel.Date, _ = time.Parse(time.RFC3339, f.FileDate)
			for _, g := range f.GameVersions {
				if l := strings.ToLower(g); loadName[l] != "" && l != "" {
					rel.Loaders = append(rel.Loaders, l)
				} else if g != "" && g[0] >= '0' && g[0] <= '9' {
					rel.Games = append(rel.Games, g)
				}
			}
			p.Releases = append(p.Releases, rel)
		}
	} else {
		var d struct {
			Body      string
			Followers int
			Gallery   []struct {
				URL      string
				Featured bool
			}
		}
		if err = get("https://api.modrinth.com/v2/project/"+url.PathEscape(h.ID), &d); err == nil {
			p.Body, p.Follows = blocks(d.Body), d.Followers
			for _, g := range d.Gallery {
				p.Pictures = append(p.Pictures, g.URL)
				if g.Featured {
					p.Banner = g.URL
				}
			}
			var vs []MV
			err = get("https://api.modrinth.com/v2/project/"+url.PathEscape(h.ID)+"/version", &vs)
			for _, v := range vs {
				rel := Release{ID: v.ID, Name: v.Number, Channel: v.Type, Games: v.Games, Loaders: v.Loaders, Downloads: v.Downs, Changes: v.Log, mr: v}
				rel.Date, _ = time.Parse(time.RFC3339, v.Date)
				p.Releases = append(p.Releases, rel)
			}
		}
	}
	slices.SortStableFunc(p.Releases, func(a, b Release) int { return b.Date.Compare(a.Date) })
	if err != nil {
		p.Err = friendly(err.Error())
	}
	um.Lock()
	projects[h.ID] = p
	um.Unlock()
	redraw()
}

// fits reports whether a release works in an instance.
func (r Release) fits(kind string, in Instance) bool {
	if kind == "modpack" || in.Name == "" {
		return true
	}
	if !slices.Contains(r.Games, in.Version) {
		return false
	}
	if kind != "mod" || len(r.Loaders) == 0 {
		return true
	}
	return slices.Contains(r.Loaders, in.Loader) || in.Loader == "quilt" && slices.Contains(r.Loaders, "fabric")
}

// install gets a project into an instance: the newest matching build, or the given release.
func install(h Hit, in Instance, rel *Release) {
	key := installKey(h, in)
	if h.Kind == "modpack" {
		job(key, "Install "+h.Title, func() error { return installPack(h, rel) })
		return
	}
	switch {
	case in.Name == "":
		note("info", "Choose which instance to install into first")
		return
	case h.Kind == "mod" && in.Loader == "":
		note("error", in.Name+" is Vanilla, so it can't load mods")
		return
	}
	job(key, "Install "+h.Title, func() error {
		defer rescan(in.Name)
		defer refreshHave(in)
		if err := snapshot(in); err != nil {
			return err
		}
		id, cf := strings.CutPrefix(h.ID, "cf:")
		var err error
		switch {
		case cf && rel != nil:
			err = cfAddFile(in, h.Kind, id, rel.cf, map[string]bool{})
		case cf:
			err = cfAdd(in, h.Kind, id, map[string]bool{})
		case rel != nil:
			seen := installed(in)
			err = addVersion(in, h.Kind, rel.mr, seen)
			if err == nil {
				err = dropOthers(in, h, rel.mr)
			}
		default:
			err = addMod(in, h.Kind, id, installed(in))
		}
		if err == nil {
			say(h.Title + " added to " + in.Name)
		}
		return err
	})
}

// dropOthers removes a different build of the same project after a chosen version went in.
func dropOthers(in Instance, h Hit, v MV) error {
	f, ok := modFile(v, filepath.Join(gameDir(in), folders[h.Kind]))
	if !ok {
		return nil
	}
	um.Lock()
	old := have[h.ID]
	if haveFor != in.Name {
		old = ""
	}
	um.Unlock()
	if old == "" || strings.TrimSuffix(old, ".disabled") == f.Path {
		return nil
	}
	return os.Remove(old)
}

func installKey(h Hit, in Instance) string {
	if h.Kind == "modpack" {
		return "pack:" + h.ID
	}
	return "add:" + h.ID + ":" + in.Name
}

func installPack(h Hit, rel *Release) error {
	say("Finding " + h.Title)
	var f File
	if id, ok := strings.CutPrefix(h.ID, "cf:"); ok {
		var x cfFile
		if rel != nil {
			x = rel.cf
		} else {
			var r struct{ Data []cfFile }
			if err := cfGet("/mods/"+id+"/files", url.Values{"pageSize": {"50"}}, &r); err != nil {
				return err
			}
			if len(r.Data) == 0 {
				return errors.New("this pack has no files")
			}
			x = slices.MaxFunc(r.Data, func(a, b cfFile) int {
				if (a.ReleaseType == 1) != (b.ReleaseType == 1) { // finished releases first
					return b.ReleaseType - a.ReleaseType
				}
				return a.ID - b.ID
			})
		}
		if x.DownloadURL == "" {
			return errors.New("the author only allows downloads from the CurseForge website. Download it there, then drop the zip on this window")
		}
		f = File{URL: x.DownloadURL, Path: x.FileName}
		for _, s := range x.Hashes {
			if s.Algo == 1 {
				f.SHA1 = s.Value
			}
		}
	} else if rel != nil {
		f, ok = modFile(rel.mr, "")
		if !ok {
			return errors.New("that release has no file to download")
		}
	} else {
		var err error
		if _, f, err = latest(h.ID, url.Values{}); err != nil {
			return err
		}
	}
	f.Path = filepath.Join(root, "packs", filepath.Base(f.Path))
	say("Downloading " + h.Title)
	if err := fetch(f); err != nil {
		return err
	}
	defer os.Remove(f.Path)
	return importPack(f.Path, h.Title, h.banner())
}

type packFile struct {
	Path      string
	Hashes    struct{ SHA1 string }
	Downloads []string
	Env       struct{ Client string }
}

// blockedFile is a CurseForge mod whose author forbids launchers from downloading it.
type blockedFile struct{ Name, Link string }

var (
	blocked    []blockedFile // guarded by mu, shown in a dialog
	blockedFor string
)

// importPack turns a .mrpack or CurseForge zip into a new instance.
func importPack(path, name, cover string) error {
	z, err := zip.OpenReader(path)
	if err != nil {
		return errors.New("that file is not a modpack")
	}
	defer z.Close()
	in := Instance{RAM: min(max(defaultRAM(), 6144), max(2048, systemRAM()*3/4))}
	readJSON := func(n string, out any) bool {
		r, err := z.Open(n)
		if err != nil {
			return false
		}
		defer r.Close()
		return json.NewDecoder(r).Decode(out) == nil
	}
	var mr struct {
		Name         string
		Files        []packFile
		Dependencies map[string]string
	}
	var cf struct {
		Name, Overrides string
		Minecraft       struct {
			Version    string
			ModLoaders []struct {
				ID      string
				Primary bool
			}
		}
		Files []struct {
			ProjectID, FileID int
			Required          *bool
		}
	}
	overrides := []string{"overrides/", "client-overrides/"}
	isCF := false
	switch {
	case readJSON("modrinth.index.json", &mr):
		in.Version = mr.Dependencies["minecraft"]
		for _, l := range []string{"fabric-loader", "quilt-loader", "forge", "neoforge"} {
			if p := mr.Dependencies[l]; p != "" {
				in.Loader, in.Pin = strings.TrimSuffix(l, "-loader"), p
			}
		}
		if in.Loader == "" && len(mr.Dependencies) > 1 {
			return errors.New("this pack uses a mod loader Rex does not support")
		}
	case readJSON("manifest.json", &cf) && cf.Minecraft.Version != "":
		isCF = true
		mr.Name, in.Version = cf.Name, cf.Minecraft.Version
		for i, l := range cf.Minecraft.ModLoaders {
			if kind, pin, ok := strings.Cut(l.ID, "-"); ok && (l.Primary || i == 0) {
				in.Loader, in.Pin = kind, pin
			}
		}
		if cf.Overrides != "" {
			overrides = []string{strings.Trim(cf.Overrides, "/") + "/"}
		}
	default:
		return errors.New("that file is not a Modrinth or CurseForge modpack")
	}
	if !safeID.MatchString(in.Version) || loadName[in.Loader] == "" || in.Pin != "" && !safeID.MatchString(in.Pin) {
		return errors.New("this pack uses a loader or version Rex does not support")
	}
	if name == "" {
		name = mr.Name
	}
	in.Name = freeName(name)
	dir := gameDir(in)
	ok := false
	defer func() {
		if !ok { // never leave half a pack behind
			os.RemoveAll(dir)
		}
	}()
	var fs []File
	var missing []blockedFile
	remember := map[string]string{}
	if isCF {
		say("Looking up the pack's mods")
		if fs, missing, remember, err = cfPackFiles(dir, func(yield func(int, int) bool) {
			for _, f := range cf.Files {
				if (f.Required == nil || *f.Required) && !yield(f.ProjectID, f.FileID) {
					return
				}
			}
		}); err != nil {
			return err
		}
	}
	for _, x := range mr.Files {
		if x.Env.Client != "unsupported" && len(x.Downloads) > 0 && filepath.IsLocal(x.Path) {
			fs = append(fs, File{x.Downloads[0], x.Hashes.SHA1, filepath.Join(dir, x.Path)})
		}
	}
	if err := fetchAll("Downloading files", fs); err != nil {
		return err
	}
	say("Unpacking settings")
	for _, prefix := range overrides {
		for _, e := range z.File {
			p, has := strings.CutPrefix(e.Name, prefix)
			if !has || e.FileInfo().IsDir() || !filepath.IsLocal(p) {
				continue
			}
			if err := unzipTo(e, filepath.Join(dir, p)); err != nil {
				return err
			}
		}
	}
	if len(remember) > 0 {
		if err := cfRemember(in, remember); err != nil {
			return err
		}
	}
	if cover != "" {
		p := filepath.Join(dir, "rex-cover")
		if fetch(File{URL: cover, Path: p}) == nil {
			in.Cover = p
		}
	}
	if err := taskCtx().Err(); err != nil {
		return errCancelled
	}
	ok = true
	addInstance(in)
	goTo("instance", in.Name)
	if len(missing) > 0 {
		mu.Lock()
		blocked, blockedFor = missing, in.Name
		mu.Unlock()
		openModal("blocked")
	}
	say(in.Name + " is ready to play")
	return nil
}

func unzipTo(e *zip.File, out string) error {
	if err := os.MkdirAll(filepath.Dir(out), 0755); err != nil {
		return err
	}
	src, err := e.Open()
	if err != nil {
		return err
	}
	defer src.Close()
	dst, err := os.Create(out)
	if err != nil {
		return err
	}
	_, err = dst.ReadFrom(src)
	if e := dst.Close(); err == nil {
		err = e
	}
	return err
}

// cfPackFiles resolves a CurseForge manifest into downloads.
func cfPackFiles(dir string, each func(func(project, file int) bool)) (fs []File, missing []blockedFile, remember map[string]string, err error) {
	remember = map[string]string{}
	var files, mods []int
	each(func(p, f int) bool { files, mods = append(files, f), append(mods, p); return true })
	if len(files) == 0 {
		return
	}
	var r struct{ Data []cfFile }
	body, _ := json.Marshal(M{"fileIds": files})
	if err = cfCall("/mods/files", url.Values{}, string(body), &r); err != nil {
		return
	}
	var ms struct {
		Data []struct {
			ID, ClassID int
			Name        string
			Links       struct{ WebsiteURL string }
		}
	}
	body, _ = json.Marshal(M{"modIds": mods})
	if err = cfCall("/mods", url.Values{}, string(body), &ms); err != nil {
		return
	}
	for _, f := range r.Data {
		folder, title, link := "mods", f.FileName, ""
		for _, m := range ms.Data {
			if m.ID == f.ModID {
				title, link = m.Name, m.Links.WebsiteURL+"/files/"+itoa(f.ID)
				for kind, class := range cfClass {
					if class == itoa(m.ClassID) && folders[kind] != "" {
						folder = folders[kind]
					}
				}
			}
		}
		if f.DownloadURL == "" {
			missing = append(missing, blockedFile{title, link})
			continue
		}
		rel := filepath.Join(folder, filepath.Base(f.FileName))
		x := File{URL: f.DownloadURL, Path: filepath.Join(dir, rel)}
		for _, h := range f.Hashes {
			if h.Algo == 1 {
				x.SHA1 = h.Value
			}
		}
		fs, remember[itoa(f.ModID)] = append(fs, x), rel
	}
	return
}

// Block is one paragraph of a project description.
type Block struct {
	Kind string // "h", "p" or "li"
	Text string
}

var (
	reDrop   = regexp.MustCompile(`(?is)<(script|style|iframe|svg|details)[^>]*>.*?</(script|style|iframe|svg|details)>|<!--.*?-->|!\[[^\]]*\](\([^)]*\)|\[[^\]]*\])|(?m)^\s*\[[^\]]+\]:.*$`)
	reBreak  = regexp.MustCompile(`(?i)<br\s*/?>|</(p|div|li|ul|ol|h[1-6]|center|tr|table)>|<hr\s*/?>`)
	reHead   = regexp.MustCompile(`(?i)<h[1-6][^>]*>`)
	reItem   = regexp.MustCompile(`(?i)<li[^>]*>`)
	reTag    = regexp.MustCompile(`</?[A-Za-z][^>]*>`)
	reLink   = regexp.MustCompile(`\[([^\]]*)\]\([^)]*\)`)
	reRef    = regexp.MustCompile(`\[([^\]]+)\]\[[^\]]*\]`)
	reMark   = regexp.MustCompile("(\\*\\*|__|~~|`)")
	reEm     = regexp.MustCompile(`(^|[\s(])[*_]([^*_\n]+)[*_]`)
	reBullet = regexp.MustCompile(`^([-*+•]|\d+[.)])\s+`)
	reRule   = regexp.MustCompile(`^[-=_*|: ]{3,}$`)
)

// blocks reduces Markdown or HTML to plain headings, paragraphs and list items.
func blocks(s string) (out []Block) {
	s = strings.ReplaceAll(s, "\r", "")
	s = reDrop.ReplaceAllString(s, "")
	s = reHead.ReplaceAllString(s, "\n\n# ")
	s = reItem.ReplaceAllString(s, "\n- ")
	s = reBreak.ReplaceAllString(s, "\n\n")
	s = html.UnescapeString(reTag.ReplaceAllString(s, ""))
	s = reRef.ReplaceAllString(reLink.ReplaceAllString(s, "$1"), "$1")
	s = reEm.ReplaceAllString(reMark.ReplaceAllString(s, ""), "$1$2")
	open := false // the last paragraph can still grow
	code := false
	for _, l := range strings.Split(s, "\n") {
		l = strings.TrimSpace(strings.TrimLeft(strings.TrimSpace(l), "> "))
		if strings.HasPrefix(l, "```") {
			code = !code
			continue
		}
		switch {
		case l == "" || reRule.MatchString(l) || code:
			open = false
		case strings.HasPrefix(l, "#"):
			if t := strings.TrimSpace(strings.Trim(l, "# ")); t != "" {
				out = append(out, Block{"h", t})
			}
			open = false
		case reBullet.MatchString(l):
			out, open = append(out, Block{"li", reBullet.ReplaceAllString(l, "")}), true
		case open:
			out[len(out)-1].Text += " " + l
		default:
			out, open = append(out, Block{"p", l}), true
		}
		if len(out) > 120 {
			break
		}
	}
	return
}

func compact(n int) string {
	switch {
	case n >= 1e6:
		return strconv.FormatFloat(float64(n)/1e6, 'f', 1, 64) + "M"
	case n >= 1e3:
		return fmt.Sprintf("%dk", n/1000)
	}
	return itoa(n)
}

func bytesText(n int64) string {
	switch {
	case n >= 1<<30:
		return fmt.Sprintf("%.1f GB", float64(n)/(1<<30))
	case n >= 1<<20:
		return fmt.Sprintf("%.1f MB", float64(n)/(1<<20))
	}
	return fmt.Sprintf("%d KB", (n+1023)>>10)
}

// ago is a friendly age: "3 days ago".
func ago(t time.Time) string {
	if t.IsZero() || t.Unix() <= 0 {
		return ""
	}
	d := time.Since(t)
	unit := func(n int, s string) string {
		if n == 1 {
			return "1 " + s + " ago"
		}
		return fmt.Sprintf("%d %ss ago", n, s)
	}
	switch {
	case d < 2*time.Minute:
		return "just now"
	case d < time.Hour:
		return unit(int(d.Minutes()), "minute")
	case d < 24*time.Hour:
		return unit(int(d.Hours()), "hour")
	case d < 30*24*time.Hour:
		return unit(int(d.Hours()/24), "day")
	case d < 365*24*time.Hour:
		return unit(int(d.Hours()/24/30), "month")
	}
	return unit(int(d.Hours()/24/365), "year")
}
