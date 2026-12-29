//go:build demo

package main

import (
	"archive/zip"
	"bytes"
	"encoding/json"
	"io"
	"net/http"
	"os"
	"path/filepath"
	"strings"
	"testing"
)

func setup(t *testing.T) Instance {
	root = t.TempDir()
	cfg = Config{Instances: []Instance{{Name: "A", Version: "1.21.11", Loader: "fabric", RAM: 2048}}}
	os.MkdirAll(modsDir(cfg.Instances[0]), 0755)
	return cfg.Instances[0]
}

func TestServersKeepExisting(t *testing.T) {
	in := setup(t)
	old := &nbtMap{}
	e := &nbtMap{}
	e.set("name", nbtTag{8, "Old"})
	e.set("ip", nbtTag{8, "old.net"})
	e.set("icon", nbtTag{8, strings.Repeat("x", 5000)})
	e.set("hidden", nbtTag{1, int8(1)})
	old.set("servers", nbtTag{9, nbtList{10, []nbtTag{{10, e}}}})
	old.set("extra", nbtTag{12, []int64{1, -2, 3}})
	p := filepath.Join(gameDir(in), "servers.dat")
	os.WriteFile(p, nbtBuild(old), 0644)
	for range 2 { // the second call must not add it again
		if err := addServer(in, "Oil", "play.oilsmp.net"); err != nil {
			t.Fatal(err)
		}
	}
	b, _ := os.ReadFile(p)
	m, err := nbtParse(b)
	if err != nil {
		t.Fatal(err)
	}
	l, _ := m.get("servers")
	items := l.V.(nbtList).Items
	if len(items) != 2 || items[0].V.(*nbtMap).str("ip") != "play.oilsmp.net" || len(items[1].V.(*nbtMap).str("icon")) != 5000 {
		t.Fatal("servers wrong")
	}
	if !bytes.Equal(nbtBuild(m), b) {
		t.Fatal("round trip differs")
	}
	os.WriteFile(p, []byte("junk"), 0644)
	if addServer(in, "x", "y.z") == nil {
		t.Fatal("damaged file was overwritten")
	}
	if got, _ := os.ReadFile(p); string(got) != "junk" {
		t.Fatal("damaged file touched")
	}
}

func TestImportPacks(t *testing.T) {
	setup(t)
	p := filepath.Join(root, "p.mrpack")
	os.WriteFile(p, packZip(3), 0644)
	if err := importPack(p, "", ""); err != nil {
		t.Fatal(err)
	}
	if err := importPack(p, "", ""); err != nil { // same name twice
		t.Fatal(err)
	}
	if len(cfg.Instances) != 3 || cfg.Instances[1].Name != "Demo Pack" || cfg.Instances[2].Name != "Demo Pack 2" || cfg.Instances[1].Pin != "0.18.4" {
		t.Fatalf("%+v", cfg.Instances)
	}
	in := cfg.Instances[1]
	if n := len(list(modsDir(in))); n != 3 {
		t.Fatal(n)
	}
	if _, err := os.Stat(filepath.Join(gameDir(in), "options.txt")); err != nil {
		t.Fatal(err)
	}
	bad := func(files map[string]any) error {
		var b bytes.Buffer
		z := zip.NewWriter(&b)
		for n, v := range files {
			w, _ := z.Create(n)
			json.NewEncoder(w).Encode(v)
		}
		z.Close()
		os.WriteFile(p, b.Bytes(), 0644)
		return importPack(p, "Bad", "")
	}
	if bad(map[string]any{"x": 1}) == nil || bad(map[string]any{"modrinth.index.json": M{"dependencies": M{"minecraft": "1.20.1", "rift": "1"}}}) == nil {
		t.Fatal("bad pack accepted")
	}
	// Paths that climb out of the instance are ignored.
	if err := bad(map[string]any{"modrinth.index.json": M{"dependencies": M{"minecraft": "1.20.1"}}, "overrides/../../../evil.txt": 1}); err != nil {
		t.Fatal(err)
	}
	filepath.Walk(root, func(p string, _ os.FileInfo, _ error) error {
		if strings.Contains(p, "evil") {
			t.Fatal("escaped to " + p)
		}
		return nil
	})
	// A failed download leaves nothing behind.
	if bad(map[string]any{"modrinth.index.json": M{"dependencies": M{"minecraft": "1.20.1"}, "files": []M{{"path": "mods/a.jar", "downloads": []string{"https://cdn.demo/missing"}}}}}) == nil {
		t.Fatal("missing file accepted")
	}
	if _, err := os.Stat(filepath.Join(root, "instances", "Bad 2")); err == nil {
		t.Fatal("half a pack left behind")
	}
}

func TestRenameToggleUndo(t *testing.T) {
	in := setup(t)
	os.WriteFile(filepath.Join(modsDir(in), "a.jar"), jar(1), 0644)
	it := scan(in).Items["mod"][0]
	if it.Title != "Cobblemon" || it.Version != "1.1.0" || it.IconKey == "" || !it.On {
		t.Fatalf("%+v", it)
	}
	if err := setEnabled(in, it, false); err != nil {
		t.Fatal(err)
	}
	it = scan(in).Items["mod"][0]
	if it.On || it.File != "a.jar.disabled" {
		t.Fatalf("%+v", it)
	}
	if err := removeItem(in, it); err != nil {
		t.Fatal(err)
	}
	if err := undo(in); err != nil {
		t.Fatal(err)
	}
	if err := renameInstance(in, "B"); err != nil {
		t.Fatal(err)
	}
	in = instance("B")
	if in.Name != "B" || len(scan(in).Items["mod"]) != 1 {
		t.Fatal("rename lost files")
	}
	if err := duplicateInstance(in); err != nil {
		t.Fatal(err)
	}
	if len(list(modsDir(instance("B 2")))) != 1 {
		t.Fatal("copy lost files")
	}
	if err := removeInstance(in); err != nil {
		t.Fatal(err)
	}
	if instance("B").Name != "" || len(cfg.Instances) != 1 {
		t.Fatal("not removed")
	}
}

func TestBlocks(t *testing.T) {
	got := blocks("# Fast\n\nA **simple** pack with [links](https://x.y) and\nwrapped snake_case_name.\n\n- one\n- two *em*\n\n<h2>More</h2><p>a &amp; b</p>")
	want := []Block{{"h", "Fast"}, {"p", "A simple pack with links and wrapped snake_case_name."}, {"li", "one"}, {"li", "two em"}, {"h", "More"}, {"p", "a & b"}}
	if len(got) != len(want) {
		t.Fatalf("%q", got)
	}
	for i := range want {
		if got[i] != want[i] {
			t.Fatalf("%q != %q", got[i], want[i])
		}
	}
}

func TestShareCode(t *testing.T) {
	in := setup(t)
	in.Server = "a.b"
	if err := export(in); err != nil {
		t.Fatal(err)
	}
	if err := importCode(toCopy); err != nil {
		t.Fatal(err)
	}
	if len(cfg.Instances) != 2 || cfg.Instances[1].Name != "A 2" || cfg.Instances[1].Server != "a.b" {
		t.Fatalf("%+v", cfg.Instances)
	}
	if importCode("REX-junk") == nil {
		t.Fatal("junk accepted")
	}
}

func TestPrefersReleases(t *testing.T) {
	vs := []MV{{ID: "a", Type: "alpha"}, {ID: "b", Type: "beta"}, {ID: "r", Type: "release"}, {ID: "old", Type: "release"}}
	if steadiest(vs).ID != "r" || steadiest(vs[:2]).ID != "b" || steadiest(vs[:1]).ID != "a" {
		t.Fatal("wrong pick")
	}
}

func TestBoostOptions(t *testing.T) {
	in := setup(t)
	opts := filepath.Join(gameDir(in), "options.txt")
	if err := tune(in); err != nil { // never opened yet: nothing to do, and nothing remembered
		t.Fatal(err)
	}
	before := "version:4671\r\nenableVsync:true\r\nmaxFps:120\r\nrenderClouds:\"fast\"\r\nrenderDistance:32\r\nparticles:2\r\nkey_key.jump:key.keyboard.space\r\n"
	os.WriteFile(opts, []byte(before), 0644)
	for range 2 { // the second time must not forget the real old values
		if err := tune(in); err != nil {
			t.Fatal(err)
		}
	}
	b, _ := os.ReadFile(opts)
	want := "version:4671\r\nenableVsync:false\r\nmaxFps:260\r\nrenderClouds:\"false\"\r\nrenderDistance:32\r\nparticles:2\r\nkey_key.jump:key.keyboard.space\r\n"
	if string(b) != want {
		t.Fatalf("tuned:\n%s", b)
	}
	os.WriteFile(opts, bytes.Replace(b, []byte("maxFps:260"), []byte("maxFps:90"), 1), 0644) // changed by hand since
	if err := untune(in); err != nil {
		t.Fatal(err)
	}
	b, _ = os.ReadFile(opts)
	if string(b) != strings.Replace(before, "maxFps:120", "maxFps:90", 1) {
		t.Fatalf("restored:\n%s", b)
	}
	if _, err := os.Stat(boostFile(in)); err == nil {
		t.Fatal("the record should be gone")
	}
}

func TestBoostEngineSwitch(t *testing.T) {
	in := setup(t)
	path := filepath.Join(gameDir(in), "config", "rexclient.properties")
	read := func() string { b, _ := os.ReadFile(path); return string(b) }
	if engine(in, true); read() != "" {
		t.Fatal("on is the default and needs no file")
	}
	if engine(in, false); !strings.Contains(read(), "BOOST=false") {
		t.Fatal(read())
	}
	os.WriteFile(path, []byte("#x\nFPS=true\nBOOST=false\nDUCK=true\n"), 0644)
	if engine(in, true); read() != "#x\nFPS=true\nBOOST=true\nDUCK=true\n" {
		t.Fatal(read())
	}
	in.Boost = true
	if f := boostFlags(in); !strings.Contains(f, "-Xms2048M") {
		t.Fatal(f)
	}
}

type spy struct{ got map[string]string }

func (s spy) RoundTrip(r *http.Request) (*http.Response, error) {
	s.got[r.URL.Host] = r.Header.Get("x-api-key")
	return &http.Response{StatusCode: 200, Body: io.NopCloser(strings.NewReader("x")), Header: http.Header{}, Request: r}, nil
}

func TestCurseKeyStaysHome(t *testing.T) {
	setup(t)
	cfg.CFKey = "secret"
	s, old := spy{map[string]string{}}, http.DefaultClient.Transport
	http.DefaultClient.Transport = s
	defer func() { http.DefaultClient.Transport = old }()
	for i, h := range []string{"edge.forgecdn.net", "cdn.modrinth.com", "evilforgecdn.net", "forgecdn.net.evil.com"} {
		if err := download(File{URL: "https://" + h + "/a.jar", Path: filepath.Join(root, itoa(i))}); err != nil {
			t.Fatal(err)
		}
	}
	for h, k := range s.got {
		if (k == "secret") != (h == "edge.forgecdn.net") {
			t.Fatalf("%s got key %q", h, k)
		}
	}
}
