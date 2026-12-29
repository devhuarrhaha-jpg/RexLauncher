module rexlauncher

go 1.26.0

require gioui.org v0.0.0-00010101000000-000000000000

replace gioui.org => ./deps/gio

require gioui.org/shader v1.0.9

replace gioui.org/shader => ./deps/shader

require github.com/go-text/typesetting v0.3.5

replace github.com/go-text/typesetting => ./deps/ts

require golang.org/x/sys v0.51.0

replace golang.org/x/sys => ./deps/sys

require golang.org/x/image v0.49.0

replace golang.org/x/image => ./deps/image

require golang.org/x/text v0.45.0

replace golang.org/x/text => ./deps/text

require golang.org/x/exp/shiny v0.0.0-20250408133849-7e4ce0ab07d0

replace golang.org/x/exp/shiny => ./deps/exp/shiny
require golang.org/x/net v0.48.0
replace golang.org/x/net => ./deps/net
require github.com/godbus/dbus/v5 v5.2.2
replace github.com/godbus/dbus/v5 => ./deps/dbus
