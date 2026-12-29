package main

import (
	"bytes"
	"compress/gzip"
	"encoding/binary"
	"errors"
	"io"
	"os"
	"path/filepath"
	"strings"
)

// A small reader and writer for Minecraft's NBT files: enough for servers.dat and level.dat.
type nbtTag struct {
	T byte
	V any // int8, int16, int32, int64, float32, float64, []byte, string, nbtList, *nbtMap, []int32 or []int64
}
type nbtList struct {
	T     byte
	Items []nbtTag
}
type nbtMap struct {
	Keys []string
	Vals []nbtTag
}

func (m *nbtMap) get(k string) (nbtTag, bool) {
	for i, x := range m.Keys {
		if x == k {
			return m.Vals[i], true
		}
	}
	return nbtTag{}, false
}

func (m *nbtMap) set(k string, v nbtTag) {
	for i, x := range m.Keys {
		if x == k {
			m.Vals[i] = v
			return
		}
	}
	m.Keys, m.Vals = append(m.Keys, k), append(m.Vals, v)
}

func (m *nbtMap) str(k string) string {
	t, _ := m.get(k)
	s, _ := t.V.(string)
	return s
}

var errNBT = errors.New("unreadable NBT data")

func nbtRead[T any](r io.Reader) (v T, err error) { err = binary.Read(r, binary.BigEndian, &v); return }

func nbtBytes(r io.Reader, n int) ([]byte, error) {
	if n < 0 || n > 64<<20 {
		return nil, errNBT
	}
	b := make([]byte, n)
	_, err := io.ReadFull(r, b)
	return b, err
}

func nbtString(r io.Reader) (string, error) {
	n, err := nbtRead[uint16](r)
	if err != nil {
		return "", err
	}
	b, err := nbtBytes(r, int(n))
	return string(b), err
}

func nbtArray[T any](r io.Reader, size int) ([]T, error) {
	n, err := nbtRead[int32](r)
	if err != nil || n < 0 || int(n)*size > 64<<20 {
		return nil, errNBT
	}
	out := make([]T, n)
	return out, binary.Read(r, binary.BigEndian, out)
}

func nbtValue(r io.Reader, t byte, depth int) (nbtTag, error) {
	if depth > 64 {
		return nbtTag{}, errNBT
	}
	var v any
	var err error
	switch t {
	case 1:
		v, err = nbtRead[int8](r)
	case 2:
		v, err = nbtRead[int16](r)
	case 3:
		v, err = nbtRead[int32](r)
	case 4:
		v, err = nbtRead[int64](r)
	case 5:
		v, err = nbtRead[float32](r)
	case 6:
		v, err = nbtRead[float64](r)
	case 7:
		v, err = nbtArray[byte](r, 1)
	case 8:
		v, err = nbtString(r)
	case 9:
		var l nbtList
		if l.T, err = nbtRead[byte](r); err != nil {
			return nbtTag{}, err
		}
		n, e := nbtRead[int32](r)
		if e != nil || n > 1<<20 || n > 0 && l.T == 0 {
			return nbtTag{}, errNBT
		}
		for range max(0, n) {
			x, e := nbtValue(r, l.T, depth+1)
			if e != nil {
				return nbtTag{}, e
			}
			l.Items = append(l.Items, x)
		}
		v = l
	case 10:
		m := &nbtMap{}
		for {
			k, e := nbtRead[byte](r)
			if e != nil {
				return nbtTag{}, e
			}
			if k == 0 {
				break
			}
			name, e := nbtString(r)
			if e != nil {
				return nbtTag{}, e
			}
			x, e := nbtValue(r, k, depth+1)
			if e != nil {
				return nbtTag{}, e
			}
			m.Keys, m.Vals = append(m.Keys, name), append(m.Vals, x)
		}
		v = m
	case 11:
		v, err = nbtArray[int32](r, 4)
	case 12:
		v, err = nbtArray[int64](r, 8)
	default:
		return nbtTag{}, errNBT
	}
	return nbtTag{t, v}, err
}

func nbtParse(b []byte) (*nbtMap, error) {
	if len(b) > 2 && b[0] == 0x1f && b[1] == 0x8b {
		z, err := gzip.NewReader(bytes.NewReader(b))
		if err != nil {
			return nil, err
		}
		if b, err = io.ReadAll(io.LimitReader(z, 64<<20)); err != nil {
			return nil, err
		}
	}
	r := bytes.NewReader(b)
	if t, err := nbtRead[byte](r); err != nil || t != 10 {
		return nil, errNBT
	}
	if _, err := nbtString(r); err != nil {
		return nil, err
	}
	v, err := nbtValue(r, 10, 0)
	if err != nil {
		return nil, err
	}
	return v.V.(*nbtMap), nil
}

func nbtPut(w *bytes.Buffer, t nbtTag) {
	str := func(s string) {
		binary.Write(w, binary.BigEndian, uint16(len(s)))
		w.WriteString(s)
	}
	switch v := t.V.(type) {
	case string:
		str(v)
	case []byte:
		binary.Write(w, binary.BigEndian, int32(len(v)))
		w.Write(v)
	case []int32:
		binary.Write(w, binary.BigEndian, int32(len(v)))
		binary.Write(w, binary.BigEndian, v)
	case []int64:
		binary.Write(w, binary.BigEndian, int32(len(v)))
		binary.Write(w, binary.BigEndian, v)
	case nbtList:
		w.WriteByte(v.T)
		binary.Write(w, binary.BigEndian, int32(len(v.Items)))
		for _, x := range v.Items {
			nbtPut(w, x)
		}
	case *nbtMap:
		for i, k := range v.Keys {
			w.WriteByte(v.Vals[i].T)
			str(k)
			nbtPut(w, v.Vals[i])
		}
		w.WriteByte(0)
	default:
		binary.Write(w, binary.BigEndian, v)
	}
}

func nbtBuild(m *nbtMap) []byte {
	var b bytes.Buffer
	b.Write([]byte{10, 0, 0})
	nbtPut(&b, nbtTag{10, m})
	return b.Bytes()
}

// addServer puts a server at the top of the game's multiplayer list, keeping everything already there.
func addServer(in Instance, name, addr string) error {
	p := filepath.Join(gameDir(in), "servers.dat")
	root := &nbtMap{}
	b, err := os.ReadFile(p)
	if err == nil {
		if root, err = nbtParse(b); err != nil {
			return errors.New("servers.dat is damaged, so it was left alone")
		}
	} else if !os.IsNotExist(err) {
		return err
	}
	list := nbtList{T: 10}
	if t, ok := root.get("servers"); ok {
		if l, ok := t.V.(nbtList); ok && l.T == 10 {
			list = l
		}
	}
	for _, x := range list.Items {
		if m, ok := x.V.(*nbtMap); ok && strings.EqualFold(m.str("ip"), addr) {
			return nil
		}
	}
	entry := &nbtMap{}
	entry.set("name", nbtTag{8, name})
	entry.set("ip", nbtTag{8, addr})
	list.Items = append([]nbtTag{{10, entry}}, list.Items...)
	root.set("servers", nbtTag{9, list})
	if err := os.MkdirAll(gameDir(in), 0755); err != nil {
		return err
	}
	if err := os.WriteFile(p+".tmp", nbtBuild(root), 0644); err != nil {
		return err
	}
	return os.Rename(p+".tmp", p)
}
