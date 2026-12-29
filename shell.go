package main

import (
	"encoding/json"
	"fmt"
	"image"
	"io"
	"net/url"
	"os"
	"os/exec"
	"path/filepath"
	"slices"
	"strings"
	"sync"
	"time"

	"gioui.org/app"
	"gioui.org/f32"
	"gioui.org/font"
	"gioui.org/io/clipboard"
	"gioui.org/io/key"
	"gioui.org/io/transfer"
	"gioui.org/layout"
	"gioui.org/op"
	"gioui.org/op/clip"
	"gioui.org/op/paint"
	"gioui.org/text"
	"gioui.org/unit"
	"gioui.org/widget"
	"gioui.org/widget/material"
	md "golang.org/x/exp/shiny/materialdesign/icons"
)

var (
	icCheck, icDown = md.NavigationCheck, md.NavigationExpandMore

	win *app.Window

	page     = "home" // home, discover, settings or instance
	open1    string   // the instance on screen
	tab      int
	detail   *Hit // the project open in Discover
	pageAt   time.Time
	modal    string
	modalAt  time.Time
	navQueue = make(chan [2]string, 16) // page changes asked for by background work

	um          sync.Mutex // versions, search results, pictures and file lists
	versions    []string
	allVersions []string // releases and snapshots
	releaseAt   = map[string]time.Time{}
	news        []News
	packs       []Hit
	feedErr     bool

	paletteEd  = newEditor()
	paletteSel int
)

type News struct {
	Title, Version, Type, Date, ShortText string
	Image                                 struct{ URL string }
}

func redraw() {
	if win != nil {
		win.Invalidate()
	}
}

// goTo changes page. It is safe to call from anywhere.
func goTo(p, inst string) {
	select {
	case navQueue <- [2]string{p, inst}:
	default:
	}
	redraw()
}
func openModal(name string) { goTo("modal", name) }

func show(p, inst string) {
	if p == "modal" {
		modal, modalAt, menu = inst, time.Now(), ""
		return
	}
	if p != page || inst != open1 && p == "instance" {
		pageAt = time.Now()
		if p == "instance" && inst != open1 {
			tab = 0
			renameEd.SetText(inst)
			argsEd.SetText(instance(inst).Args)
			serverEd.SetText(instance(inst).Server)
			filterEd.SetText("")
			lists["inst"] = nil
			go refreshHave(instance(inst))
		}
	}
	page, menu = p, ""
	if p == "instance" {
		open1 = inst
	}
	if p == "discover" {
		detail = nil
		um.Lock()
		first := len(hits) == 0 && !searching
		um.Unlock()
		if first {
			search(false)
		}
	}
	mu.Lock()
	cfg.Page, cfg.Open = page, open1
	save()
	mu.Unlock()
}

func instance(name string) Instance {
	mu.Lock()
	defer mu.Unlock()
	for _, i := range cfg.Instances {
		if i.Name == name {
			return i
		}
	}
	return Instance{}
}

func instances() []Instance { mu.Lock(); defer mu.Unlock(); return slices.Clone(cfg.Instances) }

// recent sorts by when each instance was last opened.
func recent() []Instance {
	all := instances()
	slices.SortStableFunc(all, func(a, b Instance) int { return int(b.Last - a.Last) })
	return all
}

func openPath(p string) {
	os.MkdirAll(p, 0755)
	exec.Command("explorer", p).Start()
}
func openLink(u string) {
	if strings.HasPrefix(u, "https://") || strings.HasPrefix(u, "http://") {
		exec.Command("rundll32", "url.dll,FileProtocolHandler", u).Start()
	}
}
func showFile(p string) { exec.Command("explorer", "/select,", p).Start() }

func copyText(s, done string) { mu.Lock(); toCopy = s; mu.Unlock(); note("ok", done) }

func loadFeed() {
	for wait := 5 * time.Second; ; wait *= 2 {
		hs, _, err := mrSearch(Instance{}, Query{Kind: "modpack", Sort: "Popular"}, 0)
		hs = slices.DeleteFunc(hs, func(h Hit) bool { return h.banner() == "" })
		var n struct{ Entries []News }
		err2 := get("https://launchercontent.mojang.com/v2/javaPatchNotes.json", &n)
		n.Entries = slices.DeleteFunc(n.Entries, func(e News) bool { return e.Type != "release" })
		slices.SortStableFunc(n.Entries, func(a, b News) int { return strings.Compare(b.Date, a.Date) })
		um.Lock()
		if err == nil {
			packs = hs[:min(8, len(hs))]
		}
		if err2 == nil {
			news = n.Entries[:min(4, len(n.Entries))]
		}
		feedErr = err != nil || err2 != nil
		again := feedErr
		um.Unlock()
		redraw()
		if !again {
			return
		}
		time.Sleep(min(wait, 2*time.Minute))
	}
}

func loadVersions() {
	m, err := manifest()
	for err != nil { // offline at startup: keep trying
		time.Sleep(10 * time.Second)
		m, err = manifest()
	}
	um.Lock()
	defer um.Unlock()
	for _, e := range m.Versions {
		if e.Type == "release" || e.Type == "snapshot" {
			allVersions = append(allVersions, e.ID)
			releaseAt[e.ID], _ = time.Parse(time.RFC3339, e.ReleaseTime)
		}
		if e.Type == "release" {
			versions = append(versions, e.ID)
		}
		if e.ID == "1.8" {
			break
		}
	}
	redraw()
}

func main() {
	base, _ := os.UserConfigDir()
	root = filepath.Join(base, "RexLauncher")
	os.MkdirAll(root, 0755)
	path := filepath.Join(root, "config.json")
	b, _ := os.ReadFile(path)
	if len(b) > 0 && json.Unmarshal(b, &cfg) != nil {
		os.WriteFile(path+".bad", b, 0600)
		note("error", "Your settings file was damaged. A copy is saved as config.json.bad")
	}
	resume()
	for i := range cfg.Instances {
		if cfg.Instances[i].Fabric {
			cfg.Instances[i].Loader, cfg.Instances[i].Fabric = "fabric", false
		}
	}
	th = material.NewTheme()
	th.Shaper = text.NewShaper(text.WithCollection(fonts()))
	th.Face = "Onest"
	applyTheme(cfg.Theme)
	switch cfg.Page { // older versions used other names
	case "Mods", "discover":
		show("discover", "")
	case "Settings", "settings":
		show("settings", "")
	case "instance":
		if instance(cfg.Open).Name != "" {
			show("instance", cfg.Open)
		}
	}
	go update()
	go loadFeed()
	go loadVersions()
	go watch()
	go func() {
		win = new(app.Window)
		win.Option(app.Title("Rex Launcher"), app.Size(1280, 820), app.MinSize(980, 640))
		go func() { // progress, server pings and running games change without input
			for range time.Tick(time.Second) {
				redraw()
			}
		}()
		var ops op.Ops
		started := false
		for {
			switch e := win.Event().(type) {
			case app.DestroyEvent:
				os.Exit(0)
			case app.ConfigEvent:
				focused = e.Config.Focused
			case app.FrameEvent:
				gtx := app.NewContext(&ops, e)
				if !started {
					started = true
					sound("start")
				}
				frame(gtx)
				e.Frame(gtx.Ops)
			default:
				keepWindow(e)
			}
		}
	}()
	app.Main()
}

var dropTag = new(int)

func frame(gtx C) {
	for more := true; more; {
		select {
		case n := <-navQueue:
			show(n[0], n[1])
		default:
			more = false
		}
	}
	mu.Lock()
	c := toCopy
	toCopy = ""
	mu.Unlock()
	if c != "" {
		gtx.Execute(clipboard.WriteCmd{Type: "application/text", Data: io.NopCloser(strings.NewReader(c))})
	}
	size := gtx.Constraints.Max
	paint.Fill(gtx.Ops, bg)
	if cfg.Glass && dark {
		cover(gtx, wallpaper(), size)
	}
	// Files dropped anywhere on the window.
	area := clip.Rect{Max: size}.Push(gtx.Ops)
	tag(gtx, dropTag)
	for {
		e, ok := gtx.Event(transfer.TargetFilter{Target: dropTag, Type: "text/uri-list"})
		if !ok {
			break
		}
		if d, ok := e.(transfer.DataEvent); ok {
			r := d.Open()
			b, _ := io.ReadAll(io.LimitReader(r, 1<<20))
			r.Close()
			var in Instance
			if page == "instance" {
				in = instance(open1)
			}
			go addFiles(in, uriPaths(string(b)))
		}
	}
	area.Pop()
	shortcuts(gtx)

	g := gtx
	if modal != "" {
		g = g.Disabled()
	}
	layout.Flex{}.Layout(g, layout.Rigid(sidebar), layout.Flexed(1, func(gtx C) D {
		a := float32(1)
		if age := time.Since(pageAt); age < 180*time.Millisecond && !cfg.NoAnim {
			a = float32(age) / float32(180*time.Millisecond)
			gtx.Execute(op.InvalidateCmd{})
		}
		a = 1 - (1-a)*(1-a)
		if a < 1 {
			defer paint.PushOpacity(gtx.Ops, a).Pop()
		}
		defer op.Offset(image.Pt(0, int((1-a)*float32(gtx.Dp(10))))).Push(gtx.Ops).Pop()
		gtx.Constraints.Min = gtx.Constraints.Max
		switch page {
		case "discover":
			return discover(gtx)
		case "settings":
			return settings(gtx)
		case "instance":
			if in := instance(open1); in.Name != "" {
				return instancePage(gtx, in)
			}
			show("home", "")
		}
		return home(gtx)
	}))
	if modal != "" {
		drawModal(gtx)
	}
	toastStack(gtx)
}

func uriPaths(s string) (out []string) {
	for _, l := range strings.Fields(s) {
		u, err := url.Parse(l)
		if err != nil || u.Scheme != "file" {
			continue
		}
		p := u.Path
		if len(p) > 2 && p[0] == '/' && p[2] == ':' {
			p = p[1:]
		}
		if u.Host != "" {
			p = "//" + u.Host + p
		}
		out = append(out, filepath.FromSlash(p))
	}
	return
}

func shortcuts(gtx C) {
	if shortcut(gtx, "K", key.ModShortcut) {
		if modal == "palette" {
			modal = ""
		} else {
			openPalette()
		}
	}
	if shortcut(gtx, key.NameEscape, 0) {
		switch {
		case menu != "":
			menu = ""
		case modal != "":
			modal = ""
		case page == "discover" && detail != nil:
			detail, pageAt = nil, time.Now()
		}
	}
	for i, p := range []string{"home", "discover", "settings"} {
		if shortcut(gtx, key.Name(itoa(i+1)), key.ModShortcut) && modal == "" {
			show(p, "")
		}
	}
	if shortcut(gtx, "N", key.ModShortcut) && modal == "" {
		openCreate(0)
	}
}

func openPalette() {
	paletteEd.SetText("")
	paletteSel = 0
	show("modal", "palette")
}

// navItem is one line in the sidebar.
func navItem(id string, on bool, act func(), left W, name, sub string, right W) W {
	return tap(id, act, func(gtx C, h float32) D {
		s := ease(gtx, id+"/on", on)
		gtx.Constraints.Min.X = gtx.Constraints.Max.X
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			round(gtx, wash(.05+.04*s, max(h, s)), gtx.Constraints.Min, 8)
			return D{Size: gtx.Constraints.Min}
		}, func(gtx C) D {
			t := txt(name, 14, mix(dim, fg, max(s, h, .0)), font.Medium, 1)
			if sub != "" {
				t = col(0, txt(name, 14, mix(mix(dim, fg, .7), fg, max(s, h)), font.Medium, 1), txt(sub, 12, dim, font.Normal, 1))
			}
			return pad(7, 10, 7, 8, spread(func(gtx C) D {
				return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(left), layout.Rigid(gap(10)), layout.Flexed(1, t))
			}, right))(gtx)
		})
	})
}

func sidebar(gtx C) D {
	s := image.Pt(gtx.Dp(236), gtx.Constraints.Max.Y)
	gtx.Constraints = layout.Exact(s)
	rect(gtx, side, image.Rectangle{Max: s})
	rect(gtx, line, image.Rect(s.X-gtx.Dp(1), 0, s.X, s.Y))
	nav := func(p, name string, ic []byte) W {
		c := dim
		if page == p {
			c = accent
		}
		return navItem("nav"+p, page == p, func() { show(p, "") }, icon(ic, 20, c), name, "", gap(0))
	}
	hint := func(gtx C) D {
		return layout.Background{}.Layout(gtx, func(gtx C) D {
			outline(gtx, line, gtx.Constraints.Min, 5, 1)
			return D{Size: gtx.Constraints.Min}
		}, pad(1, 6, 2, 6, txt("Ctrl K", 11, dim, font.Medium, 1)))
	}
	all := instances()
	top := col(2,
		pad(8, 0, 18, 8, wordmark(3, accent)),
		navItem("navfind", false, openPalette, icon(md.ActionSearch, 20, dim), "Quick search", "", hint),
		nav("home", "Home", md.ActionHome),
		nav("discover", "Discover", md.ActionExplore),
		nav("settings", "Settings", md.ActionSettings),
		pad(18, 0, 4, 8, spread(txt("Instances", 13, dim, font.Medium, 1), iconButton("newinst", "New instance", md.ContentAdd, func() { openCreate(0) }))),
	)
	list := longList("side", len(all), 0, 2, func(i int) W {
		in := all[i]
		right := gap(0)
		if isRunning(in.Name) {
			right = func(gtx C) D {
				round(gtx, green, image.Pt(gtx.Dp(8), gtx.Dp(8)), 4)
				return D{Size: image.Pt(gtx.Dp(8), gtx.Dp(8))}
			}
		}
		return navItem("side"+in.Name, page == "instance" && open1 == in.Name, func() { show("instance", in.Name) },
			instThumb(in, 34, 7), in.Name, loadName[in.Loader]+" "+in.Version, right)
	})
	layout.Inset{Top: 14, Left: 12, Right: 12, Bottom: 12}.Layout(gtx, func(gtx C) D {
		return layout.Flex{Axis: layout.Vertical}.Layout(gtx, layout.Rigid(top), layout.Flexed(1, func(gtx C) D {
			d := list(gtx)
			d.Size.Y = gtx.Constraints.Max.Y
			return d
		}), layout.Rigid(taskPanel))
	})
	return D{Size: s}
}

var (
	speedAt    time.Time
	speedBytes int64
	speed      float64
	shownPart  float32
)

// taskPanel shows what is running, how far it is, and lets you stop it.
func taskPanel(gtx C) D {
	mu.Lock()
	ts := make([]Task, len(tasks))
	for i, t := range tasks {
		ts[i] = Task{Key: t.Key, Title: t.Title, Detail: t.Detail, Done: t.Done, Total: t.Total}
	}
	mu.Unlock()
	if len(ts) == 0 {
		shownPart = 0
		return D{}
	}
	if d := gtx.Now.Sub(speedAt).Seconds(); d > .9 {
		n := netBytes.Load()
		speed = float64(n-speedBytes) / d
		speedAt, speedBytes = gtx.Now, n
	}
	t := ts[0]
	sub := t.Detail
	if sub == "" {
		sub = "Starting"
	}
	bar := func(gtx C) D {
		s := image.Pt(gtx.Constraints.Max.X, gtx.Dp(4))
		round(gtx, wash(.15, 1), s, 2)
		if t.Total > 0 {
			target := float32(t.Done) / float32(t.Total)
			if target < shownPart {
				shownPart = target
			}
			shownPart += (target - shownPart) * .15
			round(gtx, accent, image.Pt(int(float32(s.X)*shownPart), s.Y), 2)
			gtx.Execute(op.InvalidateCmd{At: gtx.Now.Add(30 * time.Millisecond)})
		} else if focused && !cfg.NoAnim {
			p := float32(gtx.Now.UnixMilli()%1400) / 1400
			w := s.X / 3
			defer clip.Rect{Max: s}.Push(gtx.Ops).Pop()
			at(gtx, int(float32(s.X+w)*p)-w, 0, func(gtx C) D { round(gtx, accent, image.Pt(w, s.Y), 2); return D{} })
			gtx.Execute(op.InvalidateCmd{At: gtx.Now.Add(30 * time.Millisecond)})
		}
		return D{Size: s}
	}
	foot := []string{}
	if speed > 20<<10 {
		foot = append(foot, bytesText(int64(speed))+"/s")
	}
	if len(ts) > 1 {
		foot = append(foot, fmt.Sprintf("%d more waiting", len(ts)-1))
	}
	ws := []W{spread(txt(t.Title, 13, fg, font.SemiBold, 1), iconButton("stoptask", "Cancel", md.NavigationClose, func() { cancelTask(t.Key) })),
		bar, txt(sub, 12, dim, font.Normal, 1)}
	if len(foot) > 0 {
		ws = append(ws, txt(strings.Join(foot, ", "), 12, dim, font.Normal, 1))
	}
	return pad(10, 0, 0, 0, full(panel(card, 12, col(6, ws...))))(gtx)
}

func toastStack(gtx C) {
	toastMu.Lock()
	ts := slices.Clone(toasts)
	toastMu.Unlock()
	y := gtx.Constraints.Max.Y - gtx.Dp(18)
	for i := len(ts) - 1; i >= 0; i-- {
		t := ts[i]
		life := 5 * time.Second
		if t.Kind == "error" {
			life = 12 * time.Second
		}
		id := "toast" + t.At.String()
		if f := fades[id]; f == nil {
			if t.Kind == "error" || t.Kind == "ok" {
				sound(t.Kind)
			}
		}
		on := time.Since(t.At) < life || click(id+"/x").Hovered()
		a := ease(gtx, id, on)
		if !on && a == 0 {
			toastMu.Lock()
			toasts = slices.DeleteFunc(toasts, func(x Toast) bool { return x == t })
			toastMu.Unlock()
			delete(fades, id)
			delete(clicks, id+"/x")
			continue
		}
		gtx.Execute(op.InvalidateCmd{At: t.At.Add(life)})
		ic, c := md.ActionInfo, dim
		switch t.Kind {
		case "ok":
			ic, c = md.NavigationCheck, green
		case "error":
			ic, c = md.AlertError, red
		}
		g := free(gtx)
		g.Constraints.Max.X = min(gtx.Dp(420), gtx.Constraints.Max.X-gtx.Dp(40))
		m := op.Record(gtx.Ops)
		d := pad(12, 8, 12, 14, func(gtx C) D {
			return layout.Flex{Alignment: layout.Middle}.Layout(gtx, layout.Rigid(icon(ic, 20, c)), layout.Rigid(gap(10)),
				layout.Flexed(1, txt(t.Text, 13, fg, font.Medium, 5)), layout.Rigid(gap(6)),
				layout.Rigid(button(id+"/x", "", ghost, md.NavigationClose, func() {
					toastMu.Lock()
					toasts = slices.DeleteFunc(toasts, func(x Toast) bool { return x == t })
					toastMu.Unlock()
				})))
		})(g)
		call := m.Stop()
		y -= int(float32(d.Size.Y+gtx.Dp(10)) * a)
		o := paint.PushOpacity(gtx.Ops, a)
		at(gtx, gtx.Constraints.Max.X-d.Size.X-gtx.Dp(18), y+gtx.Dp(10), func(gtx C) D {
			lift(gtx, d.Size)
			call.Add(gtx.Ops)
			return d
		})
		o.Pop()
	}
}

// drawModal dims the page and centres a dialog on it.
func drawModal(gtx C) {
	a := float32(1)
	if age := time.Since(modalAt); age < 140*time.Millisecond && !cfg.NoAnim {
		a = float32(age) / float32(140*time.Millisecond)
		gtx.Execute(op.InvalidateCmd{})
	}
	a = 1 - (1-a)*(1-a)
	size := gtx.Constraints.Max
	k := click("scrim")
	if k.Clicked(gtx) && modal != "blocked" {
		modal = ""
		return
	}
	g := gtx
	g.Constraints = layout.Exact(size)
	k.Layout(g, func(gtx C) D { rect(gtx, rgba(0, uint8(150*a)), image.Rectangle{Max: size}); return D{Size: size} })

	wide, top := unit.Dp(560), -1
	var w W
	switch modal {
	case "palette":
		wide, top = 600, gtx.Dp(110)
		w = palette
	case "create":
		w = createDialog
	case "delete":
		wide, w = 440, deleteDialog
	case "restore":
		wide, w = 440, restoreDialog
	case "boost":
		wide, w = 500, boostDialog
	case "preflight":
		wide, w = 520, preflightDialog
	case "blocked":
		wide, w = 520, blockedDialog
	default:
		modal = ""
		return
	}
	g = free(gtx)
	g.Constraints.Max = image.Pt(min(gtx.Dp(wide), size.X-gtx.Dp(40)), size.Y-gtx.Dp(60))
	g.Constraints.Min.X = g.Constraints.Max.X
	m := op.Record(gtx.Ops)
	d := w(g)
	c := m.Stop()
	if top < 0 {
		top = (size.Y - d.Size.Y) / 2
	}
	defer paint.PushOpacity(gtx.Ops, a).Pop()
	defer op.Offset(image.Pt((size.X-d.Size.X)/2, top+int((1-a)*float32(gtx.Dp(10))))).Push(gtx.Ops).Pop()
	lift(gtx, d.Size)
	area := clip.Rect{Max: d.Size}.Push(gtx.Ops) // stop clicks from reaching the scrim
	click("modalbody").Layout(func() C { g := gtx; g.Constraints = layout.Exact(d.Size); return g }(), func(gtx C) D { return D{Size: d.Size} })
	area.Pop()
	c.Add(gtx.Ops)
}

type command struct {
	Icon       W
	Name, Note string
	Run        func()
}

func commands(q string) (out []command) {
	q = strings.ToLower(strings.TrimSpace(q))
	add := func(ic W, name, sub string, run func()) {
		if q == "" || strings.Contains(strings.ToLower(name+" "+sub), q) {
			out = append(out, command{ic, name, sub, run})
		}
	}
	for _, in := range recent() {
		add(instThumb(in, 24, 5), "Play "+in.Name, loadName[in.Loader]+" "+in.Version, func() { play(in) })
	}
	ic := func(d []byte) W { return func(gtx C) D { return pad(2, 2, 2, 2, icon(d, 20, dim))(gtx) } }
	for _, in := range recent() {
		add(ic(md.FileFolder), "Open "+in.Name, "Instance", func() { show("instance", in.Name) })
	}
	add(ic(md.ContentAdd), "New instance", "Ctrl N", func() { openCreate(0) })
	add(ic(md.FileFileDownload), "Import a modpack", "File or share code", func() { openCreate(1) })
	add(ic(md.ActionExplore), "Discover", "Ctrl 2", func() { show("discover", "") })
	add(ic(md.ActionSettings), "Settings", "Ctrl 3", func() { show("settings", "") })
	add(ic(md.FileFolderOpen), "Open data folder", "", func() { openPath(root) })
	if q != "" {
		text := strings.TrimSpace(paletteEd.Text())
		for _, k := range []string{"mod", "modpack"} {
			out = append(out, command{ic(md.ActionSearch), "Search " + strings.ToLower(kindName[k]) + " for \"" + text + "\"", "Discover", func() {
				query.Kind, query.Text = k, text
				searchEd.SetText(text)
				show("discover", "")
				search(false)
			}})
		}
	}
	return
}

func palette(gtx C) D {
	cs := commands(paletteEd.Text())
	run := func(c command) { modal = ""; c.Run() }
	if !gtx.Focused(paletteEd) {
		gtx.Execute(key.FocusCmd{Tag: paletteEd})
	}
	for _, k := range []struct {
		n key.Name
		d int
	}{{key.NameDownArrow, 1}, {key.NameUpArrow, -1}} {
		for {
			e, ok := gtx.Event(key.Filter{Focus: paletteEd, Name: k.n})
			if !ok {
				break
			}
			if e, ok := e.(key.Event); ok && e.State == key.Press {
				paletteSel += k.d
			}
		}
	}
	paletteSel = max(0, min(paletteSel, len(cs)-1))
	l := scrollState("palette")
	if paletteSel < l.Position.First || paletteSel >= l.Position.First+max(1, l.Position.Count-1) {
		l.ScrollTo(max(0, paletteSel-max(0, l.Position.Count-3)))
	}
	items := longList("palette", len(cs), 0, 0, func(i int) W {
		c := cs[i]
		return tap("cmd"+itoa(i), func() { run(c) }, func(gtx C, h float32) D {
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			return layout.Background{}.Layout(gtx, func(gtx C) D {
				c := wash(.06, h)
				if i == paletteSel {
					c = wash(.11, 1)
				}
				round(gtx, c, gtx.Constraints.Min, 8)
				return D{Size: gtx.Constraints.Min}
			}, pad(8, 12, 8, 10, spread(row(12, c.Icon, txt(c.Name, 14, fg, font.Medium, 1)), meta1(c.Note))))
		})
	})
	return pad(12, 12, 12, 12, col(10,
		field(paletteEd, "Play an instance, open a page, or search for mods", md.ActionSearch, func() { paletteSel = 0 }, func() {
			if len(cs) > 0 {
				run(cs[paletteSel])
			}
		}),
		func(gtx C) D { gtx.Constraints.Max.Y = min(gtx.Constraints.Max.Y, gtx.Dp(380)); return items(gtx) }))(gtx)
}

func dialog(head string, inside W, buttons ...W) W {
	return pad(22, 24, 22, 24, col(16,
		spread(txt(head, 20, fg, font.Bold, 1), iconButton("closemodal", "Close", md.NavigationClose, func() { modal = "" })),
		inside,
		func(gtx C) D {
			gtx.Constraints.Min.X = gtx.Constraints.Max.X
			return layout.E.Layout(gtx, row(8, buttons...))
		}))
}
func closeButton(s string) W { return button("cancelmodal", s, plain, nil, func() { modal = "" }) }

func deleteDialog(gtx C) D {
	in := instance(open1)
	return dialog("Delete "+in.Name+"?", note2("The game folder, worlds and backups move to the trash folder inside Rex's data folder. You can still get them back from there."),
		closeButton("Keep it"), button("dodelete", "Delete instance", danger, md.ActionDelete, func() {
			modal = ""
			job("delete:"+in.Name, "Delete "+in.Name, func() error { return removeInstance(in) })
		}))(gtx)
}

var restoreFile Backup

func restoreDialog(gtx C) D {
	in, b := instance(open1), restoreFile
	return dialog("Restore this backup?", note2("Worlds in "+in.Name+" go back to how they were on "+b.At.Format("Monday 2 January at 15:04")+". The current worlds are kept beside them in a saves-before-restore folder."),
		closeButton("Cancel"), button("dorestore", "Restore worlds", primary, md.ActionRestore, func() {
			modal = ""
			job("restore:"+in.Name, "Restore worlds", func() error { defer rescan(in.Name); return restore(in, b.File) })
		}))(gtx)
}

var issuesOf struct { // guarded by mu
	In   Instance
	List []string
}

func preflightDialog(gtx C) D {
	mu.Lock()
	in, issues := issuesOf.In, issuesOf.List
	mu.Unlock()
	var ws []W
	for _, s := range issues {
		ws = append(ws, func(gtx C) D {
			return layout.Flex{}.Layout(gtx, layout.Rigid(icon(md.AlertWarning, 18, amber)), layout.Rigid(gap(10)), layout.Flexed(1, body(s)))
		})
	}
	return dialog("These mods will probably crash the game", inDialog("issues", 260, 8, ws), button("anyway", "Play anyway", plain, nil, func() {
		modal = ""
		job("play:"+in.Name, "Start "+in.Name, func() error { return launch(in) })
	}), button("fixmods", "Show my mods", primary, nil, func() { modal = ""; show("instance", in.Name); tab = 0 }))(gtx)
}

func blockedDialog(gtx C) D {
	mu.Lock()
	bs, name := blocked, blockedFor
	mu.Unlock()
	in := instance(name)
	var ws []W
	for i, b := range bs {
		ws = append(ws, spread(body(b.Name), button("block"+itoa(i), "Open page", plain, md.ActionOpenInNew, func() { openLink(b.Link) })))
	}
	return dialog(fmt.Sprintf("%d files need a manual download", len(bs)), col(14,
		note2("Their authors only allow downloads from the CurseForge website. Download each one, then drag the files onto the "+name+" page."),
		inDialog("blocked", 280, 8, ws)), button("modsfolder", "Open mods folder", plain, md.FileFolderOpen, func() { openPath(modsDir(in)) }),
		button("blockdone", "Done", primary, nil, func() { modal = "" }))(gtx)
}

var walls = map[string]paint.ImageOp{}

// wallpaper is a soft colour wash for glass panels to sit on. It is tiny, and scaling it up blurs it.
func wallpaper() paint.ImageOp {
	if w, ok := walls[theme.Name]; ok {
		return w
	}
	img := image.NewRGBA(image.Rect(0, 0, 64, 40))
	spots := []struct {
		x, y, r float32
		c       uint32
	}{{6, 2, 30, theme.accent}, {60, 6, 26, 0x3857a8}, {30, 44, 30, 0x7a3f7c}, {62, 40, 20, theme.accent}}
	for y := range 40 {
		for x := range 64 {
			c := mix(bg, rgb(0), .2)
			for _, s := range spots {
				d := f32.Pt(float32(x)-s.x, float32(y)-s.y)
				k := 1 - (d.X*d.X+d.Y*d.Y)/(s.r*s.r)
				if k > 0 {
					c = mix(c, rgb(s.c), k*k*.42)
				}
			}
			img.Set(x, y, c)
		}
	}
	walls[theme.Name] = paint.NewImageOp(img)
	return walls[theme.Name]
}

var searchEd = &widget.Editor{SingleLine: true, Submit: true}
