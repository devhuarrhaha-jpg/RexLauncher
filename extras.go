package main

import (
	"bytes"
	"compress/gzip"
	"encoding/base64"
	"encoding/binary"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"time"
)

var (
	toCopy      string
	serverText  = map[string]string{} // guarded by mu
	serverAsked = map[string]time.Time{}
	hostOK      = regexp.MustCompile(`^[A-Za-z0-9._:\[\]-]{1,255}$`)
	hostRe      = regexp.MustCompile(`https?://([^/"?]+)`)
)

// friendly turns raw network errors into something a player can read.
func friendly(s string) string {
	for _, k := range []string{"dial tcp", "no such host", "i/o timeout", "connection refused"} {
		if strings.Contains(s, k) {
			host := "the server"
			if m := hostRe.FindStringSubmatch(s); m != nil {
				host = m[1]
			}
			return "Can't reach " + host + ". Check your internet connection."
		}
	}
	if len([]rune(s)) > 220 {
		s = string([]rune(s)[:220]) + "…"
	}
	if s != "" {
		s = strings.ToUpper(s[:1]) + s[1:]
	}
	return s
}

func splitAddr(addr string) (string, int) {
	if h, p, err := net.SplitHostPort(addr); err == nil {
		n, _ := strconv.Atoi(p)
		return h, n
	}
	if _, srv, err := net.LookupSRV("minecraft", "tcp", addr); err == nil && len(srv) > 0 {
		return strings.TrimSuffix(srv[0].Target, "."), int(srv[0].Port)
	}
	return addr, 25565
}

func packet(body []byte) []byte { return append(binary.AppendUvarint(nil, uint64(len(body))), body...) }

// ping speaks the Minecraft server list protocol.
func ping(addr string) string {
	host, port := splitAddr(addr)
	start := time.Now()
	c, err := net.DialTimeout("tcp", net.JoinHostPort(host, strconv.Itoa(port)), 4*time.Second)
	if err != nil {
		return "Offline"
	}
	defer c.Close()
	c.SetDeadline(time.Now().Add(5 * time.Second))
	hs := binary.AppendUvarint([]byte{0}, 0xffffffff)
	hs = append(binary.AppendUvarint(hs, uint64(len(host))), host...)
	hs = append(binary.BigEndian.AppendUint16(hs, uint16(port)), 1)
	c.Write(append(packet(hs), 1, 0))
	var data []byte
	buf := make([]byte, 4096)
	for len(data) < 1<<20 {
		n, err := c.Read(buf)
		data = append(data, buf[:n]...)
		var r struct {
			Players struct{ Online, Max int }
		}
		if i := bytes.IndexByte(data, '{'); i >= 0 && json.NewDecoder(bytes.NewReader(data[i:])).Decode(&r) == nil {
			return fmt.Sprintf("Online  •  %d/%d players  •  %d ms", r.Players.Online, r.Players.Max, time.Since(start).Milliseconds())
		}
		if err != nil {
			break
		}
	}
	return "No reply"
}

func serverStatus(addr string) string {
	mu.Lock()
	defer mu.Unlock()
	if time.Since(serverAsked[addr]) > 15*time.Second {
		serverAsked[addr] = time.Now()
		go func() {
			s := ping(addr)
			mu.Lock()
			serverText[addr] = s
			mu.Unlock()
		}()
	}
	if s := serverText[addr]; s != "" {
		return s
	}
	return "Checking"
}

// Undo: hard-linked copy of the mods folder taken before every change.
func modsDir(in Instance) string { return filepath.Join(gameDir(in), "mods") }
func undoDir(in Instance) string { return filepath.Join(backupDir(in), "mods-undo") }
func snapshot(in Instance) error {
	dir := undoDir(in)
	tmp, old := dir+".tmp", dir+".old"
	// Recover a prior snapshot if the launcher closed between the directory swap steps.
	if _, err := os.Stat(dir); os.IsNotExist(err) {
		if _, oldErr := os.Stat(old); oldErr == nil {
			if err := os.Rename(old, dir); err != nil {
				return err
			}
		}
	}
	if err := os.RemoveAll(tmp); err != nil {
		return err
	}
	if err := os.MkdirAll(tmp, 0755); err != nil {
		return err
	}
	for _, name := range list(modsDir(in)) {
		src := filepath.Join(modsDir(in), name)
		info, err := os.Lstat(src)
		if err != nil {
			_ = os.RemoveAll(tmp)
			return err
		}
		if !info.Mode().IsRegular() {
			continue
		}
		dst := filepath.Join(tmp, name)
		if err := os.Link(src, dst); err == nil {
			continue
		}
		// Hard links are fast and space-efficient on the same volume; copying is a safe fallback.
		inFile, openErr := os.Open(src)
		if openErr != nil {
			_ = os.RemoveAll(tmp)
			return openErr
		}
		outFile, createErr := os.OpenFile(dst, os.O_CREATE|os.O_EXCL|os.O_WRONLY, info.Mode().Perm())
		if createErr != nil {
			_ = inFile.Close()
			_ = os.RemoveAll(tmp)
			return createErr
		}
		_, copyErr := io.Copy(outFile, inFile)
		inCloseErr := inFile.Close()
		outCloseErr := outFile.Close()
		if copyErr != nil {
			_ = os.RemoveAll(tmp)
			return copyErr
		}
		if inCloseErr != nil {
			_ = os.RemoveAll(tmp)
			return inCloseErr
		}
		if outCloseErr != nil {
			_ = os.RemoveAll(tmp)
			return outCloseErr
		}
	}
	if err := os.RemoveAll(old); err != nil {
		_ = os.RemoveAll(tmp)
		return err
	}
	hadPrevious := false
	if _, err := os.Stat(dir); err == nil {
		if err := os.Rename(dir, old); err != nil {
			_ = os.RemoveAll(tmp)
			return err
		}
		hadPrevious = true
	} else if !os.IsNotExist(err) {
		_ = os.RemoveAll(tmp)
		return err
	}
	if err := os.Rename(tmp, dir); err != nil {
		if hadPrevious {
			_ = os.Rename(old, dir)
		}
		_ = os.RemoveAll(tmp)
		return err
	}
	if hadPrevious {
		_ = os.RemoveAll(old)
	}
	return nil
}
func undo(in Instance) error {
	if _, err := os.Stat(undoDir(in)); err != nil {
		return errors.New("nothing to undo")
	}
	tmp := modsDir(in) + ".tmp"
	err := os.Rename(modsDir(in), tmp)
	if err == nil {
		err = os.Rename(undoDir(in), modsDir(in))
	}
	if err == nil {
		err = os.Rename(tmp, undoDir(in))
	}
	if err == nil {
		say("Last mod change undone")
	}
	return err
}

// Share codes: a whole setup as one line of text.
type share struct {
	N, V, L, P, S string
	R             int
	M             []string // Modrinth version IDs
}

func export(in Instance) error {
	say("Making share code")
	var hashes []string
	for _, m := range list(modsDir(in)) {
		if h := hashFile(filepath.Join(modsDir(in), m)); h != "" && strings.HasSuffix(m, ".jar") {
			hashes = append(hashes, h)
		}
	}
	s := share{N: in.Name, V: in.Version, L: in.Loader, P: in.Pin, S: in.Server, R: in.RAM}
	if len(hashes) > 0 {
		body, _ := json.Marshal(M{"hashes": hashes, "algorithm": "sha1"})
		var found map[string]struct{ ID string }
		if err := post("https://api.modrinth.com/v2/version_files", "application/json", string(body), &found); err != nil {
			return err
		}
		for _, v := range found {
			s.M = append(s.M, v.ID)
		}
	}
	var buf bytes.Buffer
	z := gzip.NewWriter(&buf)
	json.NewEncoder(z).Encode(s)
	z.Close()
	mu.Lock()
	toCopy = "REX-" + base64.RawURLEncoding.EncodeToString(buf.Bytes())
	mu.Unlock()
	if len(hashes) > len(s.M) {
		say(fmt.Sprintf("Share code copied with %d of %d mods. Only Modrinth mods can be shared", len(s.M), len(hashes)))
	} else {
		say(fmt.Sprintf("Share code copied with %d mods", len(s.M)))
	}
	return nil
}

func importCode(code string) error {
	raw, err := base64.RawURLEncoding.DecodeString(strings.TrimPrefix(strings.TrimSpace(code), "REX-"))
	if err != nil {
		return errors.New("that is not a share code")
	}
	z, err := gzip.NewReader(bytes.NewReader(raw))
	if err != nil {
		return errors.New("that is not a share code")
	}
	var s share
	if err := json.NewDecoder(io.LimitReader(z, 1<<20)).Decode(&s); err != nil {
		return err
	}
	if _, ok := loadName[s.L]; !ok || !regexp.MustCompile(`^[\w.-]+$`).MatchString(s.V) {
		return errors.New("share code has an unknown version or loader")
	}
	in := Instance{Version: s.V, Loader: s.L, Pin: s.P, Server: s.S, RAM: max(1024, min(s.R, 16384))}
	mu.Lock()
	base := s.N
	if !nameRe.MatchString(base) || strings.Trim(base, ". ") == "" {
		base = "Shared"
	}
	old := find(base)
	sync := old.Name != "" && old.Version == s.V && old.Loader == s.L && len(s.M) > 0
	mu.Unlock()
	in.Name = freeName(base)
	if sync {
		in = old
		if s.S != "" {
			in.Server = s.S
		}
		if err := snapshot(in); err != nil {
			return err
		}
	}
	if len(s.M) > 0 {
		ids, _ := json.Marshal(s.M)
		var vs []MV
		if err := get("https://api.modrinth.com/v2/versions?"+url.Values{"ids": {string(ids)}}.Encode(), &vs); err != nil {
			return err
		}
		var fs []File
		for _, v := range vs {
			if len(v.Files) > 0 {
				f := v.Files[0]
				fs = append(fs, File{f.URL, f.Hashes.SHA1, filepath.Join(modsDir(in), filepath.Base(f.Filename))})
			}
		}
		if err := fetchAll("Shared mods", fs); err != nil {
			return err
		}
		if sync {
			want := map[string]bool{"rexclient.jar": true}
			for _, f := range fs {
				want[filepath.Base(f.Path)] = true
				os.Remove(f.Path + ".disabled")
			}
			for _, m := range list(modsDir(in)) {
				if strings.HasSuffix(m, ".jar") && !want[m] && !strings.HasPrefix(m, "fabric-api") {
					p := filepath.Join(modsDir(in), m)
					if err := os.Rename(p, p+".disabled"); err != nil {
						return err
					}
				}
			}
		}
	}
	mu.Lock()
	i := slices.IndexFunc(cfg.Instances, func(x Instance) bool { return x.Name == in.Name })
	if i < 0 {
		i, cfg.Instances = len(cfg.Instances), append(cfg.Instances, in)
	} else {
		cfg.Instances[i] = in
	}
	save()
	mu.Unlock()
	goTo("instance", in.Name)
	say("Imported " + in.Name)
	return nil
}
