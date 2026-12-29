#!/bin/sh
# OpenUse setup: make an Android phone or emulator agent-ready from a Mac, over ADB.
#   ./setup.sh [install]            install the app and Shizuku, grant access, start the bridge, run doctor
#   ./setup.sh doctor               report each grant, exit 1 if any is red
#   ./setup.sh pair HOST:PORT CODE  pair with a phone over wireless debugging (once)
#   ./setup.sh rules FILE           replace the owner rules file on the phone (see docs/builds.md#build-2-agents-drive-it)
#   ./setup.sh connect              forward the MCP port and write .cache/mcp.json for an agent
#   ./setup.sh relay                run tasks the owner states on the phone through Claude Code (keep it open)
#   ./setup.sh log                  print the phone's audit log
# Options (before the command): --connect HOST:PORT, --serial ID, --apk FILE
set -eu

APP=dev.openuse.agent
SHIZUKU=moe.shizuku.privileged.api
SHIZUKU_VERSION=v13.6.0
SHIZUKU_APK_NAME=shizuku-v13.6.0.r1086.2650830c-release.apk
SHIZUKU_SHA256=6e273ab0e991c4e79bc8b1bbb9b9dd739ccac1a8712a541a214078886b7b790f
ROOT=$(cd "$(dirname "$0")" && pwd)
CACHE=$ROOT/.cache

serial=""
apk=""
connect=""
while [ $# -gt 0 ]; do
  case $1 in
    --serial) serial=$2; shift 2 ;;
    --apk) apk=$2; shift 2 ;;
    --connect) connect=$2; shift 2 ;;
    *) break ;;
  esac
done
cmd=${1:-install}

command -v adb >/dev/null || { echo "adb not found. On a Mac: brew install android-platform-tools" >&2; exit 1; }

if [ "$cmd" = pair ]; then
  [ $# -eq 3 ] || { echo "usage: $0 pair HOST:PORT CODE" >&2; exit 2; }
  exec adb pair "$2" "$3"
fi

[ -z "$connect" ] || adb connect "$connect" >/dev/null
if [ -z "$serial" ]; then
  [ -z "$connect" ] || serial=$connect
fi
if [ -z "$serial" ]; then
  n=$(adb devices | awk 'NR>1 && $2=="device"' | wc -l | tr -d ' ')
  [ "$n" -eq 1 ] || { echo "Found $n devices; need exactly one. Use --serial ID or --connect HOST:PORT." >&2; exit 1; }
fi
a() { if [ -n "$serial" ]; then adb -s "$serial" "$@"; else adb "$@"; fi; }
sh_() { a shell "$@" | tr -d '\r'; }

installed() { sh_ pm list packages "$1" | grep -qx "package:$1"; }

# The settings hold ':'-separated components; match either the short or the full form.
lists() { printf '%s' "$1" | tr ':' '\n' | grep -qxE "$APP/(\\.|$APP\\.)$2"; }

check() { # name, ok(0/1)
  if [ "$2" -eq 0 ]; then printf '  ok   %s\n' "$1"; else printf '  FAIL %s\n' "$1"; failed=1; fi
}

doctor() {
  failed=0
  echo "OpenUse doctor"
  ok=1; ! installed $APP || ok=0; check "OpenUse app installed" $ok
  ok=1; ! lists "$(sh_ settings get secure enabled_accessibility_services)" AgentAccessibilityService || ok=0; check "Accessibility service enabled" $ok
  ok=1; ! lists "$(sh_ settings get secure enabled_notification_listeners)" AgentNotificationListener || ok=0; check "Notification access granted" $ok
  ok=1; ! sh_ dumpsys package $APP | grep -q 'android.permission.POST_NOTIFICATIONS: granted=true' || ok=0; check "Notifications allowed" $ok
  ok=1; ! lists "$(sh_ settings get secure voice_interaction_service)" OpenUseInteractionService || ok=0; check "OpenUse is the phone's assistant" $ok
  ok=1; ! sh_ cmd role get-role-holders --user 0 android.app.role.HOME | grep -qx $APP || ok=0; check "OpenUse is the home app" $ok
  ok=1; ! installed $SHIZUKU || ok=0; check "Shizuku installed" $ok
  ok=1; ! sh_ pidof shizuku_server >/dev/null || ok=0; check "Shizuku bridge running" $ok
  ok=1; ! sh_ dumpsys package $APP | grep -q 'android.permission.READ_CONTACTS: granted=true' || ok=0; check "Contacts access granted" $ok
  ok=1; ! { sh_ dumpsys package $APP | grep -q 'android.permission.READ_CALENDAR: granted=true' && sh_ dumpsys package $APP | grep -q 'android.permission.WRITE_CALENDAR: granted=true'; } || ok=0; check "Calendar access granted" $ok
  ok=1; ! sh_ dumpsys package $APP | grep -q 'moe.shizuku.manager.permission.API_V23: granted=true' || ok=0; check "Shizuku permission granted to OpenUse" $ok
  [ $failed -eq 0 ] && echo "All green." || echo "Not ready. Run: $0 install"
  return $failed
}

if [ "$cmd" = doctor ]; then doctor; exit $?; fi

# run-as reaches the app's private files; it works because the build is a debug build.
if [ "$cmd" = rules ]; then
  [ $# -eq 2 ] && [ -f "$2" ] || { echo "usage: $0 rules FILE" >&2; exit 2; }
  a shell "run-as $APP sh -c 'cat > files/rules.json'" < "$2"
  echo "Rules updated."
  exit 0
fi
if [ "$cmd" = log ]; then a shell run-as $APP cat files/audit.log; exit 0; fi
connect() {
  token=$(sh_ run-as $APP cat files/token) && [ -n "$token" ] || { echo "No token yet: run ./setup.sh install, and check ./setup.sh doctor." >&2; exit 1; }
  a forward tcp:8765 tcp:8765 >/dev/null
  mkdir -p "$CACHE"
  umask 077
  printf '{"mcpServers":{"openuse":{"type":"http","url":"http://localhost:8765/mcp","headers":{"Authorization":"Bearer %s"}}}}\n' "$token" > "$CACHE/mcp.json"
}
if [ "$cmd" = connect ]; then
  connect
  echo "Forwarded localhost:8765. Agent config (holds the access token): $CACHE/mcp.json"
  echo "Claude Code: claude --mcp-config $CACHE/mcp.json"
  exit 0
fi
if [ "$cmd" = relay ]; then
  command -v claude >/dev/null || { echo "claude (Claude Code) not found on this Mac." >&2; exit 1; }
  command -v python3 >/dev/null || { echo "python3 not found." >&2; exit 1; }
  connect
  # The token goes to the phone on standard input and to the relay as a file, never on a command line.
  [ -s "$CACHE/relay-token" ] || (umask 077; od -An -N32 -tx1 /dev/urandom | tr -d ' \n' > "$CACHE/relay-token")
  a shell "run-as $APP sh -c 'cat > files/relay_token'" < "$CACHE/relay-token"
  a reverse tcp:8766 tcp:8766 >/dev/null
  echo "Phone tasks now run here through Claude Code. Leave this open; Ctrl-C stops it."
  exec python3 "$ROOT/relay/relay.py" "$CACHE/mcp.json" "$CACHE/relay-token"
fi
[ "$cmd" = install ] || { echo "unknown command: $cmd" >&2; exit 2; }

sdk=$(sh_ getprop ro.build.version.sdk)
[ "$sdk" -ge 33 ] || { echo "Android 13 (API 33) or newer needed; this device is API $sdk." >&2; exit 1; }

if [ -z "$apk" ]; then
  apk=$ROOT/app/build/outputs/apk/debug/app-debug.apk
  [ -f "$apk" ] || (cd "$ROOT" && ./gradlew --quiet assembleDebug)
fi

mkdir -p "$CACHE"
shizuku_apk=$CACHE/$SHIZUKU_APK_NAME
if [ ! -f "$shizuku_apk" ]; then
  curl -fsSL -o "$shizuku_apk.part" "https://github.com/RikkaApps/Shizuku/releases/download/$SHIZUKU_VERSION/$SHIZUKU_APK_NAME"
  mv "$shizuku_apk.part" "$shizuku_apk"
fi
echo "$SHIZUKU_SHA256  $shizuku_apk" | shasum -a 256 -c - >/dev/null || { echo "Shizuku download does not match its pinned checksum; deleting it." >&2; rm -f "$shizuku_apk"; exit 1; }

echo "Installing apps"
a install -r -g "$apk" >/dev/null
a install -r "$shizuku_apk" >/dev/null

echo "Granting access"
a shell settings put secure enabled_accessibility_services "$APP/$APP.AgentAccessibilityService"
a shell settings put secure accessibility_enabled 1
a shell cmd notification allow_listener "$APP/$APP.AgentNotificationListener"
a shell pm grant $APP moe.shizuku.manager.permission.API_V23
a shell pm grant $APP android.permission.POST_NOTIFICATIONS
a shell pm grant $APP android.permission.READ_CONTACTS
a shell pm grant $APP android.permission.READ_CALENDAR
a shell pm grant $APP android.permission.WRITE_CALENDAR
# The assistant role makes the power-button hold and corner swipe open OpenUse's panel.
a shell cmd role add-role-holder --user 0 android.app.role.ASSISTANT $APP >/dev/null
# The home role makes OpenUse the home screen; Settings, Default apps, Home app switches back.
a shell cmd role add-role-holder --user 0 android.app.role.HOME $APP >/dev/null
a shell cmd statusbar add-tile "$APP/$APP.SummonTile" >/dev/null 2>&1 || echo "Add the Ask OpenUse tile from the Quick Settings edit screen." >&2

echo "Starting the Shizuku bridge"
# Shizuku's own start.sh only appears after its manager UI is used, so run the starter it ships.
lib=$(sh_ pm path $SHIZUKU | head -1 | sed 's/^package://; s#/base.apk$##')/lib
abi=$(sh_ ls "$lib" | head -1)
a shell "$lib/$abi/libshizuku.so" >/dev/null
sh_ pidof shizuku_server >/dev/null || { echo "Shizuku bridge did not start." >&2; }

doctor
