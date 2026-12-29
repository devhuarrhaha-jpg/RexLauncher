package main

import (
	"image/color"
	"path/filepath"
	"runtime"
	"sync"
	"sync/atomic"
	"syscall"
	"unicode/utf16"
	"unsafe"

	"gioui.org/app"
)

var playSound = syscall.NewLazyDLL("winmm.dll").NewProc("PlaySoundW")

func playWav(b []byte) {
	const async, nodefault, memory = 0x1, 0x2, 0x4
	playSound.Call(uintptr(unsafe.Pointer(&b[0])), 0, async|nodefault|memory)
}

func inUse(path string) bool {
	p, err := syscall.UTF16PtrFromString(path)
	if err != nil {
		return false
	}
	h, err := syscall.CreateFile(p, syscall.GENERIC_READ, 0, nil, syscall.OPEN_EXISTING, 0, 0)
	if err != nil {
		return err == syscall.Errno(32) // another program has it open
	}
	syscall.CloseHandle(h)
	return false
}

var (
	dwm      = syscall.NewLazyDLL("dwmapi.dll").NewProc("DwmSetWindowAttribute")
	kernel   = syscall.NewLazyDLL("kernel32.dll").NewProc("GlobalMemoryStatusEx")
	openDlg  = syscall.NewLazyDLL("comdlg32.dll").NewProc("GetOpenFileNameW")
	hwnd     atomic.Uintptr
	tint     atomic.Uint32
	tintDark atomic.Bool
)

func keepWindow(e any) {
	if v, ok := e.(app.Win32ViewEvent); ok && v.HWND != 0 {
		hwnd.Store(v.HWND)
		paintTitle()
	}
}

// tintTitle makes the title bar match the theme: fully on Windows 11, light or dark on Windows 10.
func tintTitle(c color.NRGBA, dark bool) {
	tint.Store(uint32(c.R) | uint32(c.G)<<8 | uint32(c.B)<<16)
	tintDark.Store(dark)
	paintTitle()
}

func paintTitle() {
	h := hwnd.Load()
	if h == 0 {
		return
	}
	var on int32
	if tintDark.Load() {
		on = 1
	}
	c := tint.Load()
	dwm.Call(h, 20, uintptr(unsafe.Pointer(&on)), 4)
	dwm.Call(h, 35, uintptr(unsafe.Pointer(&c)), 4)
}

// systemRAM is the PC's memory in MB.
var systemRAM = sync.OnceValue(func() int {
	var m struct {
		length, load                                                       uint32
		total, avail, totalPage, availPage, totalVirt, availVirt, extended uint64
	}
	m.length = uint32(unsafe.Sizeof(m))
	if ok, _, _ := kernel.Call(uintptr(unsafe.Pointer(&m))); ok == 0 {
		return 8192
	}
	return int(m.total >> 20)
})

type openFileName struct {
	size                      uint32
	owner, instance           uintptr
	filter, customFilter      *uint16
	maxCustom, filterIndex    uint32
	file                      *uint16
	maxFile                   uint32
	fileTitle                 *uint16
	maxFileTitle              uint32
	initialDir, title         *uint16
	flags                     uint32
	fileOffset, fileExtension uint16
	defExt                    *uint16
	custData, hook            uintptr
	templateName              *uint16
	reserved                  uintptr
	reserved2, flagsEx        uint32
}

// pickFiles shows the Windows file picker. Call it off the UI goroutine: it blocks.
func pickFiles(name, pattern string, many bool) (out []string) {
	runtime.LockOSThread()
	defer runtime.UnlockOSThread()
	buf := make([]uint16, 32<<10)
	filter := utf16.Encode([]rune(name + "\x00" + pattern + "\x00\x00"))
	const explorer, mustExist, pathExists, noChdir, multi = 0x80000, 0x1000, 0x800, 0x8, 0x200
	o := openFileName{owner: hwnd.Load(), filter: &filter[0], file: &buf[0], maxFile: uint32(len(buf)), flags: explorer | mustExist | pathExists | noChdir}
	if many {
		o.flags |= multi
	}
	o.size = uint32(unsafe.Sizeof(o))
	if ok, _, _ := openDlg.Call(uintptr(unsafe.Pointer(&o))); ok == 0 {
		return nil
	}
	var parts []string
	for i := 0; i < len(buf) && buf[i] != 0; {
		s := syscall.UTF16ToString(buf[i:])
		parts = append(parts, s)
		i += len(utf16.Encode([]rune(s))) + 1
	}
	if len(parts) == 1 {
		return parts
	}
	for _, p := range parts[min(1, len(parts)):] {
		out = append(out, filepath.Join(parts[0], p))
	}
	return
}
