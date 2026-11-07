#!/usr/bin/env bash
# End-to-end checks on a running emulator. Usage: scripts/e2e.sh [case...]
# Cases: play quality subtitles sleep background gestures search comments sponsor ytmp3 ytvideo dlpause takeout advanced theme signin account nav menu
#        queue closeundo frame transcript newest live lyrics channel select foryou watchtime backup offline saved
#        localsearch autoclear labels mix shorts size alerts highlight perf
#        tv sync install (on request: a second emulator, the atube-tv AVD, as TV=emulator-5556)
#        shots (on request only: screenshots of every screen into build/e2e/$SHOTS)
#        (default: all of them; `account` skips unless someone signed in on this emulator once)
# `source scripts/e2e.sh --lib` only defines the helpers, for poking at the app by hand.
# The `car` and `driving` cases run on the Android Automotive AVD instead: SERIAL=emulator-5556 scripts/e2e.sh car driving
set -u
cd "$(dirname "${BASH_SOURCE[0]}")/.."
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
A="$SDK/platform-tools/adb -s ${SERIAL:-emulator-5554}"
PKG=com.atube
OUT=build/e2e; mkdir -p "$OUT/pulled"
BBB=https://www.youtube.com/watch?v=aqz-KE-bpKQ # Big Buck Bunny, 10 min, up to 2160p60
ZOO=https://www.youtube.com/watch?v=jNQXAC9IVRw # "Me at the zoo", 19 s, 240p
TED=https://www.youtube.com/watch?v=iG9CE55wbtY # a TED talk with 65 caption tracks (TTML)
RICK=https://www.youtube.com/watch?v=dQw4w9WgXcQ # a music video (lyrics) with comments every few minutes
# A video with a SponsorBlock "sponsor" segment at 10.5–52.9 s (from the API, 2026-09-29).
SPONSORED=${SPONSORED:-https://www.youtube.com/watch?v=Qynz2aD1bLs}

ui() { $A shell uiautomator dump /sdcard/ui.xml >/dev/null 2>&1; $A shell cat /sdcard/ui.xml; }
# Taps the first node whose text or content-desc matches exactly, waiting up to $2 × 2 s for it.
tap() {
  for _ in $(seq 1 "${2:-15}"); do
    b=$(ui | tr '>' '\n' | grep -F -e "text=\"$1\"" -e "content-desc=\"$1\"" | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
    if [ -n "$b" ]; then set -- $b; $A shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); return 0; fi
    sleep 2
  done
  echo "  no '$1' on screen. Visible text:"; ui | grep -oE '(text|content-desc)="[^"]+"' | head -20 | sed 's/^/    /'; return 1
}
seen() { for _ in $(seq 1 "${2:-15}"); do ui | grep -qE "$1" && return 0; sleep 2; done; echo "  never saw: $1"; return 1; }
open() { $A shell am start -a android.intent.action.VIEW -d "$1" -n $PKG/.Main >/dev/null 2>&1; }
session() { $A shell dumpsys media_session | grep -A30 "package=$PKG"; }
state() { session | grep -m1 -oE 'state=[A-Z_]+\([0-9]\)'; }
speed() { session | grep -m1 -oE 'speed=[0-9.]+'; }
playing() { for _ in $(seq 1 "${1:-30}"); do [ "$(state)" = "state=PLAYING(3)" ] && return 0; sleep 2; done; echo "  not playing: $(state)"; return 1; }
# Pauses through the media session (paused controls don't hide), shows the controls and opens the player menu.
menu() {
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
  controls
  tap "Player settings"
}
# The end of the open player settings (Picture, Stats for nerds): the sheet scrolls.
menu_end() { sleep 1; $A shell input swipe 540 2000 540 900 300; sleep 1; $A shell input swipe 540 2000 540 900 300; sleep 1; }
# Scrolls the player's details a little at a time until $1 (a regex) shows, either way ($2: up or down).
scroll_to() {
  local i; for i in 1 2 3 4 5 6; do ui | grep -qE "$1" && return 0
    if [ "${2:-down}" = up ]; then $A shell input swipe 540 1100 540 1600 300; else $A shell input swipe 540 1600 540 1100 300; fi; sleep 1
  done; ui | grep -qE "$1" || { echo "  never saw: $1"; return 1; }
}
# Shows the player controls by tapping an empty spot of the video (a tap toggles them, so look first).
controls() { for _ in 1 2 3; do ui | grep -qF 'content-desc="Player settings"' && return 0; $A shell input tap 150 450; sleep 1.5; done; }
# Seeks to $1 percent by tapping the seek bar (pauses first, then plays on).
seek() {
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
  controls
  local b; b=$(ui | tr '>' '\n' | grep -F android.widget.SeekBar | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $1 $b; $A shell input tap $(( $2 + ($4 - $2) * $1 / 100 )) $(( ($3 + $5) / 2 ))
  $A shell input keyevent KEYCODE_MEDIA_PLAY
}
shot() { $A exec-out screencap -p > "$OUT/$1.png"; }
# The color of one screen pixel as rrggbb.
pixel() { shot pixel; ffmpeg -v error -i "$OUT/pixel.png" -vf "crop=1:1:$1:$2" -f rawvideo -pix_fmt rgb24 - | xxd -p; }
files() { $A shell ls /sdcard/Download/Atube/ 2>/dev/null | tr -d '\r' | sort; }
# Restarts the app and waits for its tab bar (a cold start is slow on a busy host; the window shows before the UI).
# The queue (and the video it brings back) is forgotten, so each case starts with an empty player.
fresh() {
  $A shell am force-stop $PKG; $A shell run-as $PKG rm -f files/queue.json files/restoring; $A shell am start -n $PKG/.Main >/dev/null
  for _ in $(seq 1 30); do ui | grep -qF 'text="Downloads"' && break; sleep 1; done; sleep 1
}
# Like fresh, keeping what the player holds (case_queue).
restart() {
  $A shell am force-stop $PKG; $A shell am start -n $PKG/.Main >/dev/null
  for _ in $(seq 1 30); do ui | grep -qF 'text="Downloads"' && break; sleep 1; done; sleep 1
}
# Replaces the app's settings, e.g. `prefs expert true theme Black quality 480` (booleans, ints, strings; debug builds allow run-as).
prefs() {
  local xml="<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map>"
  # 480p unless a case asks otherwise: on a busy host Mac the emulator's VP9 decoder can't keep up with 1080p60
  # (measured 2026-10-13 at load 17: NonTube and Atube both stall in BUFFERING there).
  [[ " $* " == *" quality "* ]] || set -- "$@" quality 480
  # The checks read English labels, and the end-of-video cases were written for autoplay off (0.24 defaults: Russian, on)
  [[ " $* " == *" lang "* ]] || set -- "$@" lang en
  [[ " $* " == *" autoplay "* ]] || set -- "$@" autoplay false
  while [ $# -ge 2 ]; do
    case $2 in
      true|false) xml+="<boolean name=\"$1\" value=\"$2\" />";;
      [0-9]*) xml+="<int name=\"$1\" value=\"$2\" />";;
      *) xml+="<string name=\"$1\">$2</string>";;
    esac
    shift 2
  done
  $A shell am force-stop $PKG
  echo "$xml</map>" | $A shell "run-as $PKG sh -c 'mkdir -p shared_prefs; cat > shared_prefs/prefs.xml'" # (a fresh install has no folder yet)
}
# Waits for $1 new files after snapshot $2, then checks each with ffprobe for every stream kind in $3 (e.g. "video audio").
expect_files() {
  local want=$1 before=$2 kinds=$3 new
  for _ in $(seq 1 "${4:-90}"); do
    new=$(comm -13 <(echo "$before") <(files))
    [ "$(echo "$new" | grep -c .)" -ge "$want" ] && break; sleep 2
  done
  [ "$(echo "$new" | grep -c .)" -ge "$want" ] || { echo "  expected $want new file(s), got: ${new:-none}"; return 1; }
  sleep 3 # IS_PENDING flips after the copy
  while IFS= read -r f; do
    $A pull "/sdcard/Download/Atube/$f" "$OUT/pulled/" >/dev/null
    s=$(ffprobe -v error -show_entries stream=codec_type,codec_name -of csv=p=0 "$OUT/pulled/$f" | tr '\n' ' ')
    echo "  $f → $s"
    for k in $kinds; do echo "$s" | grep -q "$k" || { echo "  missing $k stream"; return 1; }; done
  done <<< "$new"
}
# Back to the tabs with the player collapsed.
# Backs out of the player, sheets and pushed screens only (never out of the app), then waits for the collapse animation.
tabs() {
  local x; for _ in $(seq 1 8); do
    x=$(ui)
    echo "$x" | grep -qF 'text="Downloads"' && { sleep 1; return 0; }
    # (an open sheet hides what's under it, so its title counts too)
    echo "$x" | grep -qE 'content-desc="(Back|Minimize|Player settings|Exit fullscreen)"|text="(Up next|Comments|Download|Quality|Speed|Player settings|Chapters|Transcript|Description|Captions|Sleep timer)"' \
      && $A shell input keyevent KEYCODE_BACK
    sleep 1.5
  done
}
# The bounds ("x1 y1 x2 y2") of the n-th ⋮ among YouTube's search results: below "On YouTube" when the phone's own hits come first.
more_bounds() {
  local x y; x=$(ui | tr '>' '\n'); y=$(echo "$x" | grep -F 'text="On YouTube"' | grep -oE 'bounds="\[[0-9]+,[0-9]+' | grep -oE '[0-9]+$')
  echo "$x" | grep -F 'content-desc="More actions"' | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | paste -d' ' - - - - | awk -v y="${y:-0}" '$2 > y' | sed -n "${1}p"
}
tap_more() { local b; b=$(more_bounds "$1"); [ -n "$b" ] || { echo "  no ⋮ number $1 among the results"; return 1; }; set -- $b; $A shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); }
# Hides the on-screen keyboard if it's up (on a TV it covers the rows under a field).
nokeys() { $A shell dumpsys input_method | grep -q 'mInputShown=true' && { $A shell input keyevent KEYCODE_BACK; sleep 1; }; return 0; }
# Clickable nodes TalkBack can't name: no text or description on them or on anything inside them (merged semantics).
unlabeled() {
  ui > "$OUT/labels.xml"
  xmllint --xpath '//node[@clickable="true" and @text="" and @content-desc="" and not(.//node[@text!="" or @content-desc!=""])]' "$OUT/labels.xml" 2>/dev/null \
    | grep -oE '<node [^>]*' | sed -E 's/.*class="([^"]*)".*bounds="\[([0-9]+),([0-9]+)\]\[([0-9]+),([0-9]+)\]".*/\1 \2 \3 \4 \5/' \
    | awk -v w=1080 -v h=2340 '$4 < w - 2 && $5 < h - 260 && $4 > $2 + 8 && $5 > $3 + 8 { printf "%s [%s,%s][%s,%s]\n", $1, $2, $3, $4, $5 }'
  # (a node cut off by the screen's edge or the bottom bar has its labelled parts out of view: skipped)
}
[ "${1:-}" = --lib ] && return 0

# A case returns 0 to pass, 2 to skip (an outside condition, explained in its output), anything else to fail.
run() {
  echo "▶ $1"; "case_$1"; local rc=$?
  case $rc in 0) PASS=$((PASS+1)); echo "  PASS";; 2) SKIP=$((SKIP+1)); echo "  SKIP";; *) FAIL=$((FAIL+1)); echo "  FAIL";; esac
}

case_play() { # a link opened from outside plays within 30 s; also reports start time with the app warm
  fresh; local t=$(date +%s); open "$BBB" && playing || return 1; echo "  playing after $(( $(date +%s) - t )) s (cold)"
  open "$ZOO"; t=$(date +%s); playing || return 1; echo "  playing after $(( $(date +%s) - t )) s (warm)"
}
case_quality() { # Expert: pick 1080p, and stats for nerds reports it
  prefs expert true; fresh; open "$BBB" && playing || return 1
  menu || return 1
  # downloaded here before (dlpause): the copy plays; stream it for the quality menu
  if ui | grep -qF 'text="Playing your downloaded copy"'; then tap "Playing your downloaded copy" && playing && menu || return 1; fi
  tap "Quality" && tap "1080p60" || return 1
  menu && menu_end && tap "Stats for nerds" || return 1
  seen 'Resolution +1920x1080' 15 || { shot quality; return 1; }
}
case_subtitles() { # English captions (TTML) show up as text over the video
  local code; code=$(curl -s -o /dev/null -w '%{http_code}' "https://www.youtube.com/api/timedtext?v=${TED##*v=}&lang=en&fmt=ttml")
  [ "$code" = 429 ] && { echo "  YouTube's caption endpoint answers 429 to this IP (rate limit after heavy testing)"; return 2; }
  fresh; open "$TED" && playing || return 1
  menu && tap "Captions" && tap "English" 5 || return 1
  seek 12
  # a line of text inside the video box (it ends above y=757 in portrait), other than the pills
  for _ in $(seq 1 15); do
    ui | grep -qF 'text="Downloads"' && { echo "  the player isn't open"; shot subtitles; return 1; } # the tabs show only when it's collapsed
    ui | tr '>' '\n' | grep -E 'bounds="\[[0-9]+,[0-9]+\]\[[0-9]+,([2-6][0-9]{2}|7[0-4][0-9])\]"' \
      | grep -oE 'text="[^"]{8,}"' | grep -vE 'text="[0-9:]+ / [0-9:]+"|text="Skipped|text="Most replayed"|text="Set loop end"|text="Frame by frame|text="Skips silence' \
      | head -1 | sed 's/^/  caption: /' | grep . && return 0
    sleep 2
  done
  shot subtitles; echo "  no caption on the video"; return 1
}
case_sleep() { # the sleep timer counts down in the menu
  fresh; open "$BBB" && playing || return 1
  menu && tap "Sleep timer" && tap "15 minutes" || return 1
  menu && seen 'Pauses in 1[45] min' 5
}
case_background() { # Home while playing: PiP opens and playback goes on
  prefs; fresh; open "$BBB" && playing || return 1
  $A shell input keyevent KEYCODE_HOME; sleep 6
  playing 3 || return 1
  $A shell dumpsys activity activities | grep -qiE 'mode=pinned|windowingMode=pinned' || { echo "  no PiP window"; return 1; }
  open "$BBB" # back to full screen for the next cases
}
case_gestures() { # long-press shows 2× only while held; a drag down collapses the player, a drag up on the mini player opens it
  fresh; open "$BBB" && playing || return 1; sleep 2
  # Playback logs the boost (the session reports speed 0 whenever a busy emulator rebuffers, and uiautomator
  # leaves the "2×" pill out of its dump while a finger is down)
  local held="" try
  for try in 1 2 3; do
    # held between the top row and the middle buttons (a hold on a button is a press)
    $A logcat -c; $A shell input swipe 300 310 300 310 3000
    $A logcat -d -s Atube:I | grep -q 'boost on' && { held=yes; break; }; sleep 2
  done
  [ -n "$held" ] || { echo "  no 2× while held"; return 1; }
  sleep 1; $A logcat -d -s Atube:I | grep -q 'boost off' || { echo "  2× still on after release"; return 1; }
  echo "  held: 2×, released: normal speed"
  # slow swipes: a busy emulator delivers few touch events, and a real finger gives many more
  $A shell input swipe 150 300 150 1900 800; sleep 2
  local b=""; for _ in 1 2 3 4 5; do
    b=$(ui | tr '>' '\n' | grep -F 'content-desc="Close player"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
    [ -n "$b" ] && break; sleep 1
  done
  [ -n "$b" ] || { echo "  no mini player after the drag down"; shot gestures; return 1; }
  echo "  dragged down: mini player"
  set -- $b; $A shell input swipe 300 $(( ($2+$4)/2 )) 300 300 800; sleep 2 # from the mini player's thumbnail, upward
  seen 'content-desc="Player settings"|text="Up next"' 5 || { echo "  player didn't open"; shot gestures; return 1; }
  echo "  dragged up: player open"
}
case_search() { # type a query, submit, open the first video
  fresh; tabs; tap "Search" || return 1
  sleep 1 # the search screen focuses its field
  $A shell input text "big%sbuck%sbunny%s60fps"; $A shell input keyevent KEYCODE_ENTER
  # YouTube's title, or DeArrow's ("Big Buck Bunny (2008) [60fps 4K]"; on by default)
  seen 'text="Big Buck Bunny[^"]*60fps' 20 || return 1
  local t; t=$(ui | tr '>' '\n' | grep -oE 'text="Big Buck Bunny[^"]*60fps[^"]*"' | head -1 | sed 's/^text="//; s/"$//')
  tap "$t" && playing
}
case_comments() {
  fresh; open "$BBB" && playing || return 1
  # The chip sits past the screen's edge: scroll the row of chips first
  local b; b=$(ui | tr '>' '\n' | grep -F 'text="Download"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b; [ -n "${2:-}" ] && $A shell input swipe 900 $(( ($2+$4)/2 )) 200 $(( ($2+$4)/2 )) 400
  tap "Comments" && seen 'text="[0-9]+ replies"' 20 || return 1
  # each comment answers with Reply; signed out, the box under them leads to Sign in
  seen 'text="Reply"' && seen 'text="Sign in to comment"'
}
case_highlight() { # a link to a comment (a reply notification's) opens the video's comments with that one first
  fresh
  # a comment from the end of Big Buck Bunny's first page (7 likes), so it's only on screen when it's put first
  $A shell am start -a android.intent.action.VIEW -d "'https://www.youtube.com/watch?v=aqz-KE-bpKQ&lc=UgzfE-vBIjRUHBZbRN14AaABAg'" $PKG >/dev/null
  seen 'text="Comments"' 40 && seen 'text="@warlocktherobot5322' 30 # scrolled to it, so the sort chips are above
}
case_alerts() { # new-video alerts are on from the start, scheduled, and ask to be left out of the battery saver
  $A shell dumpsys deviceidle whitelist -$PKG >/dev/null 2>&1
  prefs; fresh
  $A shell dumpsys jobscheduler $PKG | grep -q 'SystemJobService' || { echo "  no check scheduled"; return 1; }
  tabs; tap "Account"; tap "Settings"; tap "Search settings"; $A shell input text "new%svideos"; nokeys
  seen 'text="Alerts may come late"' || return 1
  tap "Allow" && sleep 2 && { tap "Allow" 5 || tap "ALLOW" 5; }
  sleep 2; ! ui | grep -qF 'text="Alerts may come late"' || { echo "  still asks after Allow"; return 1; }
}
case_sponsor() { # a sponsor segment is skipped by itself
  fresh; $A logcat -c; open "$SPONSORED" && playing || return 1
  for _ in $(seq 1 30); do $A logcat -d -s Atube:I | grep -q 'skipped sponsor' && { $A logcat -d -s Atube:I | grep -m1 skipped | sed 's/^/  /'; return 0; }; sleep 2; done
  echo "  no skip logged"; return 1
}
# Opens the player if it shows as the mini player (tap on its title).
player() { ui | grep -qF 'content-desc="Close player"' && { local b; b=$(ui | tr '>' '\n' | grep -F 'content-desc="Close player"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' '); set -- $b; $A shell input tap 300 $(( ($2+$4)/2 )); sleep 2; }; return 0; }
download() { # opens $1, picks download option $2, expects one file with the stream kinds in $3
  local before; before=$(files)
  fresh; open "$1" && playing || return 1
  player; tap "Download" && tap "$2" && expect_files 1 "$before" "$3" 90
}
case_ytmp3()   { download "$ZOO" "MP3" audio; }
case_ytvideo() { download "$ZOO" "Best 240p" "video audio"; }
case_dlpause() { # pause keeps yt-dlp's .part file, resume continues it (not from 0), and the file ends up saved
  local before; before=$(files)
  $A shell run-as $PKG rm -rf files/dl
  fresh; open "$BBB" && playing || return 1
  # 480p: the copy plays offline-first in later cases, and the emulator stalls decoding 1080p60
  player; tap "Download" && scroll_to 'text="480p"' && tap "480p" || return 1
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; tabs; tap "Downloads" || return 1
  seen 'text="[0-9]+%' 30 || return 1
  tap "Pause" && seen 'text="Paused"' 10 || return 1
  local part; part=$($A shell "run-as $PKG find files/dl -name '*.part' -size +1k" | tr -d '\r' | head -1)
  [ -n "$part" ] || { echo "  no .part file kept"; return 1; }
  local at; at=$($A logcat -d -s Atube:I | grep -oE 'paused at [0-9]+%' | tail -1 | grep -oE '[0-9]+')
  echo "  paused at ${at:-?}% with $(basename "$part")"
  $A logcat -c; tap "Resume" || return 1
  local from=""; for _ in $(seq 1 90); do from=$($A logcat -d -s Atube:I | grep -oE 'starts at [0-9]+%' | head -1 | grep -oE '[0-9]+'); [ -n "$from" ] && break; sleep 1; done
  echo "  resumed at ${from:-?}%"
  [ -n "$at" ] && [ -n "$from" ] && [ "$from" -ge $(( at > 0 ? at - 1 : 1 )) ] || { echo "  yt-dlp started over instead of resuming"; return 1; }
  expect_files 1 "$before" "video audio" 300
}
case_takeout() { # import a 2-channel subscriptions.csv through the system file picker, then the feed fills
  printf 'Channel Id,Channel Url,Channel Title\nUCSMOQeBJ2RAnuFungnQOxLg,http://www.youtube.com/channel/UCSMOQeBJ2RAnuFungnQOxLg,Blender\nUCBR8-60-B28hp2BmDPdntcQ,http://www.youtube.com/channel/UCBR8-60-B28hp2BmDPdntcQ,YouTube\n' > "$OUT/subscriptions.csv"
  $A push "$OUT/subscriptions.csv" /sdcard/Download/subscriptions.csv >/dev/null
  $A shell am force-stop $PKG; $A shell run-as $PKG rm -f files/subs.json files/feed.bin
  fresh; tabs; tap "Subscriptions" && tap "Import subscriptions" || return 1
  sleep 3
  for _ in 1 2 3; do ui | grep -qF 'text="subscriptions.csv"' && break; tap "Show roots" 3 && sleep 1 && tap "Downloads" 5; sleep 3; done
  tap "subscriptions.csv" || return 1
  seen 'text="Blender"' 10 && seen 'text="YouTube"' 5 || return 1
  seen 'text="(Blender|YouTube) · [^"]* ago"' 30 # a feed video, dated like "2 days ago"
}
case_advanced() { # Settings › Advanced (found by search): its switch shows and hides Stats for nerds
  prefs expert false; fresh; open "$BBB" && playing || return 1
  menu || return 1; sleep 1; menu_end # its row is at the end of the sheet
  ui | grep -qF 'Stats for nerds' && { echo "  Stats for nerds shown with the switch off"; return 1; }
  tabs; tap "Account" && tap "Settings" && tap "Search settings" || return 1
  $A shell input text stats; sleep 2
  tap "Stats for nerds and fine speed" || return 1
  open "$BBB"; sleep 2; menu || return 1; sleep 1; menu_end; seen 'Stats for nerds' 5
}
case_theme() { # Black: the background behind the lists is pure black (#000000)
  prefs theme Black; $A shell run-as $PKG rm -f files/subs.json files/feed.bin; fresh; tabs; tap "Downloads" || return 1; sleep 2
  local c; c=$(pixel 540 1700); echo "  pixel: #$c"
  [ "$c" = 000000 ] || { shot theme; return 1; }
  prefs theme Light; fresh; tabs; tap "Downloads" || return 1; sleep 2
  c=$(pixel 540 1700); echo "  light pixel: #$c"; [ "$c" != 000000 ]
}
case_signin() { # Sign in opens Google's own page in the app; backing out is reported, not a crash
  [ "$($A shell run-as $PKG cat shared_prefs/session.xml 2>/dev/null | grep -c 'signedIn" value="true')" = 1 ] && { echo "  already signed in on this emulator"; return 2; }
  fresh; tabs; tap "Library" && tap "Sign in" || return 1
  seen 'android.webkit.WebView' 30 || { shot signin; return 1; }
  seen 'to continue to YouTube|Email or phone|Use your Google Account' 30 || { shot signin; return 1; }
  ui | grep -oE 'text="[^"]*(Email|phone|Google|Sign in)[^"]*"' | sort -u | head -3 | sed 's/^/  /'
  shot signin
  $A shell input keyevent KEYCODE_BACK
  seen 'text="Sign-in cancelled"' 5 || { shot signin-back; ui | grep -oE '(text|content-desc)="[^"]+"' | head -8 | sed 's/^/    /'; return 1; }
}
case_account() { # signed in (by hand, once): Home has recommendations, and History and Watch later open
  [ "$($A shell run-as $PKG cat shared_prefs/session.xml 2>/dev/null | grep -c 'signedIn" value="true')" = 1 ] || { echo "  nobody signed in on this emulator"; return 2; }
  fresh; tabs; tap "Home" || return 1
  seen 'text="[^"]+ · [0-9.]+[KMB]? views' 30 || { shot account; return 1; }
  tap "Library" && tap "View all" && tap "YouTube" && seen 'text="History"' 5 && seen ' views|text="Nothing here yet"' 30 || return 1
  $A shell input keyevent KEYCODE_BACK; tap "Watch later" && seen 'text="Watch later"' 5 && seen ' views|text="Nothing here yet"' 30
}
case_nav() { # each tab keeps its screens; the open tab again goes to its first screen; Back from You goes Home, not out
  fresh; tabs
  tap "Account" && tap "Settings" && seen 'text="Search settings"' 10 || return 1
  tap "Library" && seen 'text="View all"' 10 || return 1
  tap "Home" && seen 'text="Search settings"' 5 || { echo "  Home lost its Settings screen"; return 1; }
  tap "Home"; sleep 2
  ui | grep -qF 'text="Search settings"' && { echo "  Home again didn't go back to its first screen"; return 1; }
  tap "Library" && seen 'text="View all"' 5 || return 1
  $A shell input keyevent KEYCODE_BACK; sleep 2
  $A shell dumpsys activity activities | grep -m1 topResumedActivity | grep -q "$PKG" || { echo "  Back from You left the app"; return 1; }
  ui | grep -qF 'text="View all"' && { echo "  Back from You stayed on You"; return 1; }
  return 0
}
case_menu() { # ⋮ on a video: Play next comes first, and Go to channel opens its channel
  fresh; tabs; tap "Search" || return 1
  sleep 1 # the search screen focuses its field
  $A shell input text "big%sbuck%sbunny%s60fps"; $A shell input keyevent KEYCODE_ENTER
  seen 'text="On YouTube"|content-desc="More actions"' 20 || return 1; sleep 1
  tap_more 1 && seen 'text="Play next"' 5 || return 1
  local y1 y2
  y1=$(ui | tr '>' '\n' | grep -F 'text="Play next"' | grep -oE 'bounds="\[[0-9]+,[0-9]+' | grep -oE '[0-9]+$')
  y2=$(ui | tr '>' '\n' | grep -F 'text="Download"' | grep -oE 'bounds="\[[0-9]+,[0-9]+' | grep -oE '[0-9]+$')
  [ -n "$y1" ] && [ -n "$y2" ] && [ "$y1" -lt "$y2" ] || { echo "  Play next isn't first ($y1, Download at $y2)"; return 1; }
  tap "Go to channel" && seen 'text="Subscribe"|text="Subscribed"' 30
}
case_queue() { # the queue and the paused video come back after the app is killed
  fresh; open "$BBB" && playing || return 1
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
  $A shell input swipe 540 1900 540 1000 400; sleep 2 # down to Up next
  tap "More actions" && tap "Add to queue" || return 1
  scroll_to 'text="Queue · 1"' up || return 1 # it goes above Up next, where the list was
  sleep 3 # kept a second after a change
  restart
  seen 'content-desc="Close player"' 30 || { echo "  no mini player after the restart"; shot queue; return 1; }
  open "$BBB"; sleep 3; $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
  scroll_to 'text="Queue · 1"' down
}
case_closeundo() { # closing the player can be undone: the same video comes back
  fresh; open "$BBB" && playing || return 1
  tabs; tap "Close player" || return 1
  seen 'text="Player closed"' 5 || return 1
  tap "Undo" && seen 'content-desc="Close player"|content-desc="Player settings"' 20
}
case_frame() { # Save frame puts the picture into Pictures/Atube
  fresh; open "$BBB" && playing || return 1; sleep 3
  local before after; before=$($A shell ls /sdcard/Pictures/Atube 2>/dev/null | grep -c png)
  menu && menu_end && tap "Save frame" || return 1
  sleep 5; after=$($A shell ls /sdcard/Pictures/Atube 2>/dev/null | grep -c png)
  [ "$after" -gt "$before" ] || { echo "  no new picture"; return 1; }
  echo "  saved: $($A shell ls -t /sdcard/Pictures/Atube | head -1 | tr -d '\r')"
}
case_transcript() { # the transcript lists the video's words with their times
  local code; code=$(curl -s -o /dev/null -w '%{http_code}' "https://www.youtube.com/api/timedtext?v=${TED##*v=}&lang=en&fmt=ttml")
  [ "$code" = 429 ] && { echo "  YouTube's caption endpoint answers 429 to this IP (rate limit after heavy testing)"; return 2; }
  fresh; open "$TED" && playing || return 1
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1
  # the action is at the end of its row: scroll the row first
  local b; b=$(ui | tr '>' '\n' | grep -F 'text="Download"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b; [ -n "${2:-}" ] && $A shell input swipe 900 $(( ($2+$4)/2 )) 200 $(( ($2+$4)/2 )) 400
  tap "Transcript" && seen 'text="Search the transcript"' 10 || return 1
  seen 'text="[0-9]+:[0-9]{2}"' 30
}
case_newest() { # Comments › Newest: the first comment is minutes or hours old
  fresh; open "$RICK" && playing || return 1
  $A shell input keyevent KEYCODE_MEDIA_PAUSE
  scroll_to 'text="Comments"' && tap "Comments" && tap "Newest" || return 1
  local first=""; for _ in $(seq 1 15); do
    first=$(ui | grep -oE 'text="[0-9]+ (second|minute|hour|day|week|month|year)s? ago( · edited)?"' | head -1)
    echo "$first" | grep -qE '(second|minute|hour)s? ago' && { echo "  newest: $first"; return 0; }; sleep 2
  done
  echo "  first comment: ${first:-none}"; return 1
}
case_live() { # a live stream (whatever YouTube's Live filter finds for "news"): the LIVE pill, then its chat
  local ids id; ids=$(curl -s -A "Mozilla/5.0" -H "Accept-Language: en" "https://www.youtube.com/results?search_query=news&sp=EgJAAQ%253D%253D" | grep -oE '"videoId":"[A-Za-z0-9_-]{11}"' | cut -d'"' -f4 | awk '!s[$0]++' | head -3)
  [ -n "$ids" ] || { echo "  YouTube's search found nothing live"; return 2; }
  for id in $ids; do # some streams turn their chat off: the first with one
    echo "  $id"
    fresh; open "https://www.youtube.com/watch?v=$id" && playing || return 1
    $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1 # paused controls don't hide
    controls; seen 'text="● LIVE"|text="LIVE · ' 10 || return 1
    echo "  $(ui | grep -oE 'text="(● LIVE|LIVE · [^"]*)"' | head -1)"
    $A shell input keyevent KEYCODE_MEDIA_PLAY
    scroll_to 'text="Live chat"' && break
    echo "  (no chat on this one)"
  done
  tap "Live chat" || return 1
  seen 'text="@[^"]*  [^"]' 30 || return 1 # "@author  message"
  echo "  chat: $(ui | grep -oE 'text="@[^"]*  [^"]*"' | head -1)"
}
case_lyrics() { # a song's synced lyrics (LRCLIB); its M4A then gets an .lrc beside it
  local before; before=$(files)
  fresh; open "$RICK" && playing || return 1
  # synced lines (the search field comes with them); the list follows the song, which may resume anywhere
  tap "Lyrics" && seen 'text="Search the lyrics"' 20 && seen 'text="(We[^"]*re no strangers to love|Never gonna [a-z ]+)"' 5 || return 1
  $A shell input keyevent KEYCODE_BACK; sleep 1
  tap "Download" && scroll_to 'text="M4A"' && tap "M4A" || return 1
  local new; for _ in $(seq 1 60); do
    new=$(comm -13 <(echo "$before") <(files)); echo "$new" | grep -q '\.lrc$' && echo "$new" | grep -q '\.m4a$' && break; sleep 2
  done
  echo "$new" | sed 's/^/  /'
  local lrc; lrc=$(echo "$new" | grep '\.lrc$' | head -1)
  [ -n "$lrc" ] || { echo "  no .lrc saved"; return 1; }
  local line; line=$($A shell cat "'/sdcard/Download/Atube/$lrc'" | tr -d '\r' | grep -m1 'strangers'); echo "  $line"
  echo "$line" | grep -q '^\[0[0-9]:' || { echo "  the .lrc has no synced lines"; return 1; }
}
case_channel() { # a channel page: Popular sorts it, About and Posts load, and a search inside it finds videos
  fresh; open "https://www.youtube.com/channel/UCSMOQeBJ2RAnuFungnQOxLg" # Blender
  tap "Popular" 20 && seen 'text="Play all"' 5 || return 1
  # Posts and About are at the end of the tab chips: scroll them
  local b; b=$(ui | tr '>' '\n' | grep -F 'text="Videos"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b; [ -n "${2:-}" ] && $A shell input swipe 900 $(( ($2+$4)/2 )) 100 $(( ($2+$4)/2 )) 400
  tap "About" && seen 'text="Links"|text="More info"' 15 || return 1
  echo "  about: $(ui | grep -oE 'text="[0-9.,KMB]+ (subscribers|videos)"' | head -2 | tr '\n' ' ')"
  tap "Posts" && seen 'text="[^"]{40,}' 15 || return 1 # a post's text (its time may be below the screen)
  tap "Search Blender" && sleep 1 && $A shell input text "geometry" && $A shell input keyevent KEYCODE_ENTER || return 1
  seen 'text="Blender · [^"]*views' 20 || return 1 # a result's meta line (the search replaces the tab's videos)
  echo "  search: $(ui | grep -oE 'text="[^"]*Geometry[^"]*"' | head -1)"
}
case_select() { # ⋮ › Select on search results, pick a second video, hide both (with Undo); the tabs come back
  fresh; tabs; tap "Search" || return 1
  sleep 1; $A shell input text "big%sbuck%sbunny%s60fps"; $A shell input keyevent KEYCODE_ENTER # videos, no channel first
  seen 'text="Big Buck Bunny[^"]*60fps' 20 || return 1
  sleep 1; tap_more 1 && tap "Select" && seen 'text="1 selected"' 5 || return 1
  local b; b=$(more_bounds 2)
  if [ -z "$b" ]; then # the phone's own hits pushed the rest down: scroll, and take the last ⋮ in view
    $A shell input swipe 540 1700 540 900 300; sleep 1
    b=$(ui | tr '>' '\n' | grep -F 'content-desc="More actions"' | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | paste -d' ' - - - - | tail -1)
  fi
  [ -n "$b" ] || { echo "  only one video in the feed"; return 1; }
  set -- $b; $A shell input tap 300 $(( ($2+$4)/2 )) # its title: a tap picks it
  seen 'text="2 selected"' 5 || return 1
  tap "Hide" && seen 'text="2 hidden"' 5 && tap "Undo" || return 1
  seen 'text="Downloads"' 5
}
case_perf() { # start-up with and without the baseline profile, and scrolling Home (printed; fails if the profile makes start-up slower)
  $A shell dumpsys package $PKG | grep -q 'flags=\[.*DEBUGGABLE' && { echo "  a debug build ignores compiled code: NOINSTALL=1 with the release APK installed"; return 2; }
  # The median of 3 cold starts, in ms (am start -W: until the first frame).
  cold() { local t=(); for _ in 1 2 3; do $A shell am force-stop $PKG; sleep 1; t+=($($A shell am start -W -n $PKG/.Main | grep -oE 'TotalTime: [0-9]+' | grep -oE '[0-9]+')); sleep 3; done; printf '%s\n' "${t[@]}" | sort -n | sed -n 2p; }
  $A shell cmd package compile -m verify -f $PKG >/dev/null # like a fresh sideload: no compiled code yet
  local before; before=$(cold)
  # what ProfileInstaller does on a phone, then the background compile it leads to
  $A shell am broadcast -a androidx.profileinstaller.action.INSTALL_PROFILE -n $PKG/androidx.profileinstaller.ProfileInstallReceiver >/dev/null
  $A shell cmd package compile -m speed-profile -f $PKG >/dev/null
  local after; after=$(cold)
  echo "  cold start: $before ms without the profile, $after ms with it ($($A shell dumpsys package $PKG | grep -m1 -oE 'status=[a-z-]+'))"
  $A shell input keyevent KEYCODE_HOME; sleep 2
  local warm; warm=$($A shell am start -W -n $PKG/.Main | grep -oE 'TotalTime: [0-9]+' | grep -oE '[0-9]+'); echo "  warm start: $warm ms"
  tabs; tap "Home"; sleep 5
  $A shell dumpsys gfxinfo $PKG reset >/dev/null
  for _ in 1 2 3 4 5; do $A shell input swipe 540 1700 540 500 250; sleep 0.7; done
  echo "  scrolling Home: $($A shell dumpsys gfxinfo $PKG | grep -m1 -E 'Janky frames:' | sed 's/^ *//')"
  [ -n "$before" ] && [ -n "$after" ] && [ "$after" -le $(( before * 12 / 10 )) ]
}
case_size() { # Display size grows everything: the "Downloads" tab's label is 30 % wider at 130 %
  width() { ui | tr '>' '\n' | grep -m1 -F 'text="Downloads"' | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | paste -d' ' - - - - | awk '{print $3-$1}'; }
  prefs uiSize 100; fresh; local a; a=$(width)
  prefs uiSize 130; fresh; local b; b=$(width)
  prefs
  echo "  Downloads tab label: $a px at 100 %, $b px at 130 %"
  [ -n "$a" ] && [ -n "$b" ] && [ $(( b * 100 / a )) -ge 120 ] && [ $(( b * 100 / a )) -le 140 ]
}
case_labels() { # every button on the main screens has a name TalkBack can read
  local bad=0
  check() { local u; u=$(unlabeled); [ -z "$u" ] && return 0; echo "  $1, unlabeled:"; echo "$u" | sed 's/^/    /'; bad=1; }
  fresh; tabs; tap "Home"; sleep 4; check Home
  tap "More actions" && sleep 1 && check "a video's menu"; $A shell input keyevent KEYCODE_BACK; sleep 1
  tabs; tap "Search" && sleep 1 && $A shell input text "bunny" && sleep 3 && check Search; $A shell input keyevent KEYCODE_BACK; $A shell input keyevent KEYCODE_BACK
  tabs; tap "Downloads" && sleep 2 && check Downloads
  tabs; tap "Library" && sleep 2 && check You
  tap "Account" && sleep 1 && check "the account sheet" && tap "Settings" && sleep 2 && check Settings
  open "$BBB" && playing || return 1
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1; controls; check "the player"
  tap "Player settings" && sleep 1 && check "the player settings"
  return $bad
}
case_mix() { # the offline mix: Build now downloads one video it picked, named "mix"; the Saved list has a Mix chip
  prefs offlineMix true mixCount 1 mixQuality 480
  local before; before=$(files)
  fresh; tabs; tap "Account" && tap "Settings" && tap "Search settings" || return 1
  sleep 1; $A shell input text "build%snow"; sleep 2
  tap "Build now" || return 1
  expect_files 1 "$before" "video audio" 300 || return 1
  comm -13 <(echo "$before") <(files) | grep -q '] mix\.' || { echo "  not named as the mix's"; return 1; }
  $A shell input keyevent KEYCODE_BACK; sleep 1 # the keyboard covers the tabs
  tabs; tap "Downloads" && tap "Mix" && seen 'text="[^"]*Offline mix[^"]*"' 10 || return 1
  prefs
}
case_shorts() { # a channel's Shorts tab: a Short opens in Shorts and plays; a swipe up plays the next; Back leaves it playing in the mini player
  fresh; open "https://www.youtube.com/channel/UCX6OQ3DkcsbYNE6H8uQQuVA" # MrBeast: lots of Shorts
  tap "Shorts" 20 && sleep 3 && seen 'content-desc="More actions"' 20 || return 1
  # the first card's "Shorts" label (the first "Shorts" is the tab)
  local b; b=$(ui | tr '>' '\n' | grep -F 'text="Shorts"' | sed -n 2p | grep -oE 'bounds="[^"]+"' | grep -oE '[0-9]+' | tr '\n' ' ')
  [ -n "$b" ] || { echo "  no Short on the tab"; return 1; }
  set -- $b; $A shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
  playing 30 || return 1
  ui | grep -qF 'content-desc="Close player"' && { echo "  it opened the normal player"; return 1; }
  local t1 t2; t1=$(session | grep -m1 -oE 'description=[^,]+')
  $A shell input swipe 540 1700 540 500 300; sleep 3
  playing 30 || return 1
  t2=$(session | grep -m1 -oE 'description=[^,]+')
  echo "  ${t1#description=} → ${t2#description=}"
  [ -n "$t2" ] && [ "$t1" != "$t2" ] || { echo "  the swipe didn't move to the next Short"; return 1; }
  $A shell input keyevent KEYCODE_BACK; sleep 2
  seen 'content-desc="Close player"' 10 && playing 10
}
case_localsearch() { # search finds what's on the phone first: a watched video while typing, and "On this phone" above YouTube's results
  fresh; open "$BBB" && playing || return 1 # in the history now
  fresh; tabs; tap "Search" || return 1
  sleep 1; $A shell input text "buck"
  seen 'text="Big Buck Bunny[^"]*"' 15 || return 1 # the hint row (suggestions are lower case)
  $A shell input keyevent KEYCODE_ENTER
  seen 'text="On this phone"' 20 && seen 'text="On YouTube"' 5
}
case_autoclear() { # a self-cleaning playlist lets a video go once it's watched (Undo brings it back)
  $A shell am force-stop $PKG; $A shell run-as $PKG cp files/local.json files/local.e2e 2>/dev/null
  echo '{"playlists":[{"id":"e2e","name":"Later","at":1,"autoClear":true,"items":[{"id":"jNQXAC9IVRw","url":"'"$ZOO"'","title":"Me at the zoo","channel":"jawed","duration":19000,"position":0,"at":1}]}]}' \
    | $A shell "run-as $PKG sh -c 'cat > files/local.json'"
  local rc=1
  ( fresh; tabs; tap "Library" && scroll_to 'text="Later"' && tap "Later" && seen 'text="Remove when watched"' 10 || exit 1
    tap "More actions" && seen 'text="Share"' 5 || exit 1
    if ui | grep -qF 'text="Mark as unwatched"'; then tap "Mark as unwatched"; sleep 2; tap "More actions" && seen 'text="Share"' 5 || exit 1; fi
    tap "Mark as watched" && seen 'text="Removed from Later"' 10 && tap "Undo" && seen 'text="Me at the zoo"' 10 ) && rc=0
  $A shell am force-stop $PKG; $A shell "run-as $PKG sh -c 'test -f files/local.e2e && mv files/local.e2e files/local.json'"
  return $rc
}
case_foryou() { # signed out with a history: Home is For you, made on the phone
  fresh; tabs; tap "Home" || return 1
  seen 'text="For you"' 40 || return 1
  seen 'content-desc="More actions"' 10 || return 1
  echo "  first: $(ui | grep -oE 'text="[^"]{12,}"' | sed -n 2p)"
}
case_watchtime() { # a break after 1 minute pauses the video once (Keep watching plays on); the You tab shows the week
  prefs breakAfter 1; fresh; open "$BBB" && playing || return 1
  seen 'text="Time for a break\?"' 60 || return 1
  [ "$(state)" = "state=PAUSED(2)" ] || { echo "  still playing: $(state)"; return 1; }
  tap "Keep watching" && playing 10 || return 1
  tabs; tap "Library" && scroll_to 'text="Watched this week: [0-9]' || return 1
  echo "  $(ui | grep -oE 'text="Watched this week: [^"]*"')"
}
case_backup() { # the backup player (debug: forceBackup): yt-dlp finds the streams, and the video plays
  # (a video never downloaded here: a saved copy would play instead)
  prefs forceBackup true; fresh; $A logcat -c; open "$TED" && playing 60 || return 1
  $A logcat -d -s Atube:I | grep -m1 'backup player:' | sed 's/^.*Atube *: */  /' | grep . || { echo "  played, but not through the backup player"; return 1; }
  $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1 # paused controls don't hide
  controls; seen 'text="Backup player"' 5
}
case_offline() { # airplane mode: a downloaded video still plays (its copy), and the shell says it's offline
  local id=${ZOO##*v=}
  files | grep -q "\[$id\]" || { case_ytvideo >/dev/null || return 1; }
  fresh; $A shell cmd connectivity airplane-mode enable; sleep 3
  $A logcat -c; open "$ZOO"; local ok=1
  # the player covers the top bar: the banner shows once it's down
  playing 20 && $A logcat -d -s Atube:I | grep -q 'playing the downloaded copy' && tabs && seen 'text="Offline · what[^"]*s saved still plays"' 5 && ok=0
  $A shell cmd connectivity airplane-mode disable; sleep 3
  return $ok
}
case_saved() { # the Downloads tab: a saved file's ⋮ › Delete hides it, and Undo brings it back
  local id=${ZOO##*v=}
  files | grep -q "\[$id\]" || { case_ytvideo >/dev/null || return 1; }
  fresh; tabs; tap "Downloads" && seen 'text="Saved"' 10 || return 1
  local n; n=$(ui | grep -c 'content-desc="More actions"')
  tap "More actions" && tap "Delete" && seen 'text="Deleted"' 5 && tap "Undo" || return 1
  sleep 2; [ "$(ui | grep -c 'content-desc="More actions"')" -eq "$n" ] || { echo "  the file didn't come back"; return 1; }
}
TV=${TV:-emulator-5556}
case_tv() { # Android TV: the TV home lists Atube; over the playing video the D-pad seeks, Center brings the controls, Play/Pause pauses
  local A="$SDK/platform-tools/adb -s $TV" # the helpers act on the TV
  $A install -r -g "app/build/outputs/apk/debug/app-$($A shell getprop ro.product.cpu.abi | tr -d '\r')-debug.apk" >/dev/null || { echo "  install failed"; return 1; }
  $A shell cmd package query-activities -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER | grep -q 'name=com.atube.Tv' || { echo "  no TV launcher entry"; return 1; }
  prefs; $A shell am start -n $PKG/.Tv >/dev/null
  seen 'text="Atube"' 40 || return 1
  shot tv-home
  open "$BBB" && playing 40 || return 1
  sleep 6 # the controls hide
  # where playback is now: the session's position, moved on by the time since its update
  pos() { local s; s=$(session | grep -m1 -oE 'position=[0-9]+, buffered position=[0-9]+, speed=[0-9.]+, updated=[0-9]+')
    local now; now=$($A shell cat /proc/uptime | awk '{printf "%d", $1 * 1000}')
    echo "$s" | awk -v n="$now" -F'[=, ]+' '{ printf "%d", $2 + (n - $8) * $6 }'; }
  local p1 p2; for _ in 1 2 3 4; do # a slow first start (buffering) keeps the controls up longer
    p1=$(pos); $A shell input keyevent KEYCODE_DPAD_RIGHT; sleep 2; p2=$(pos)
    [ $((p2 - p1)) -ge 9000 ] && break; sleep 4
  done
  echo "  D-pad right: ${p1} → ${p2} ms"
  [ $((p2 - p1)) -ge 9000 ] || { echo "  the D-pad didn't seek"; return 1; }
  # Center over the playing video brings the controls (the debug build logs what each key did; a dump is slower than the hide)
  $A logcat -c; $A shell input keyevent KEYCODE_DPAD_CENTER; sleep 1; shot tv-player
  $A logcat -d -s Atube:D | grep -q 'tv key 23: controls' || { echo "  Center didn't bring the controls: $($A logcat -d -s Atube:D | grep -m1 'tv key')"; return 1; }
  $A shell input keyevent KEYCODE_MEDIA_PLAY_PAUSE; sleep 2
  [ "$(state)" = "state=PAUSED(2)" ] || { echo "  Play/Pause didn't pause: $(state)"; return 1; }
}
case_sync() { # the phone and the TV pair through the gateway (adb forward), see the same code, merge, and send a video
  local P="$A" T="$SDK/platform-tools/adb -s $TV"
  on() { local A="$1"; shift; "$@"; } # run a helper on one device
  settings_pair() { # Settings, searched for "paired" (no scrolling on either screen), › Pair a new device
    tap "Account" 15 && tap "Settings" && tap "Search settings" || return 1
    sleep 1; $A shell input text "paired"; sleep 2; nokeys
    tap "Pair a new device" && seen 'text="On the other device' 10
  }
  on "$P" prefs sync true deviceName Phone; on "$T" prefs sync true deviceName TV
  $P shell run-as $PKG rm -f files/sync.json; $T shell run-as $PKG rm -f files/sync.json # not paired yet
  $P forward tcp:47812 tcp:47812 >/dev/null || return 1
  on "$P" fresh; on "$T" fresh
  on "$P" settings_pair || return 1
  on "$T" settings_pair || return 1
  on "$T" tap "Through the network's gateway" || return 1
  local c1 c2; for _ in $(seq 1 15); do
    c1=$(on "$P" ui | grep -oE 'text="[0-9]{3} [0-9]{3}"' | head -1); c2=$(on "$T" ui | grep -oE 'text="[0-9]{3} [0-9]{3}"' | head -1)
    [ -n "$c1" ] && [ -n "$c2" ] && break; sleep 2
  done
  echo "  phone $c1, TV $c2"
  [ -n "$c1" ] && [ "$c1" = "$c2" ] || { echo "  the codes differ or never showed"; return 1; }
  $T logcat -c; $P logcat -c
  on "$P" tap "Codes match" && on "$T" tap "Codes match" || return 1
  local m=""; for _ in $(seq 1 30); do m=$($T logcat -d -s Atube:I | grep -m1 'sync: merged'); [ -n "$m" ] && break; sleep 2; done
  echo "  TV: ${m##*: }"; [ -n "$m" ] || { echo "  no sync on the TV"; return 1; }
  $P logcat -d -s Atube:I | grep -m1 'sync: merged' | sed 's/^.*: /  phone: /'
  # Play on: from the TV's first video in Home to the phone
  on "$T" tabs; on "$T" tap "Home"; sleep 2
  on "$T" tap "More actions" 15 && on "$T" tap "Play on Phone" 10 || return 1
  for _ in $(seq 1 15); do $P logcat -d -s Atube:I | grep -q 'sync: play' && { $P logcat -d -s Atube:I | grep -m1 'sync: play' | sed 's/^.*: /  phone: /'; break; }; sleep 2; done
  on "$P" playing 30 || return 1
  # The phone → the TV: the phone knows the TV as 127.0.0.1 (it came through adb forward), so a port of its own leads there
  phone_to_tv || return 1
  on "$T" open "$BBB" && on "$T" playing 40 || return 1
  on "$P" tabs; on "$P" tap "Account" && on "$P" tap "Settings" && on "$P" tap "Search settings" || return 1
  sleep 1; $P shell input text "paired"; sleep 2; on "$P" nokeys
  on "$P" tap "Remote for TV" 15 && on "$P" tap "Play or pause" || return 1
  for _ in $(seq 1 10); do [ "$(on "$T" state)" = "state=PAUSED(2)" ] && break; sleep 1; done
  [ "$(on "$T" state)" = "state=PAUSED(2)" ] || { echo "  the TV still plays: $(on "$T" state)"; return 1; }
  echo "  remote: paused the TV"
  $P shell input keyevent KEYCODE_BACK; on "$P" tabs; on "$P" tap "Search" || return 1
  sleep 1; $P shell input text "big%sbuck%sbunny"; on "$P" tap "Search on TV" 10 || return 1
  on "$T" seen 'text="Big Buck Bunny[^"]*"' 30 || return 1
  echo "  search on TV: $(on "$T" ui | grep -oE 'text="Big Buck Bunny[^"]*"' | head -1)"
  on "$P" prefs; on "$T" prefs # sync off again
}
# The phone reaches the TV's port 47812 through its own 47813: adb reverse to the Mac, adb forward to the TV (the sync case's pairing first).
phone_to_tv() {
  $T forward tcp:47813 tcp:47812 >/dev/null && $P reverse tcp:47813 tcp:47813 >/dev/null || return 1
  $P shell am force-stop $PKG
  $P shell "run-as $PKG sed -i 's/\"port\":47812/\"port\":47813/' files/sync.json"
  on "$P" restart; sleep 5 # it syncs as it starts
}
case_install() { # the phone sends its Atube to the TV, which says it's older (debug: oldVersion); the TV installs it after its own confirm
  local P="$A" T="$SDK/platform-tools/adb -s $TV"
  on() { local A="$1"; shift; "$@"; }
  $P shell run-as $PKG test -f files/sync.json && $T shell run-as $PKG test -f files/sync.json || { echo "  not paired: run sync first"; return 2; }
  on "$T" prefs sync true deviceName TV oldVersion true; on "$P" prefs sync true deviceName Phone
  $T shell appops set $PKG REQUEST_INSTALL_PACKAGES allow
  local before ver; before=$($T shell dumpsys package $PKG | grep -m1 lastUpdateTime)
  ver=$($P shell dumpsys package $PKG | grep -m1 -oE 'versionName=[^ ]+' | cut -d= -f2 | tr -d '\r')
  on "$T" fresh; phone_to_tv || return 1
  on "$P" tap "Account" && on "$P" tap "Settings" && on "$P" tap "Search settings" || return 1
  sleep 1; $P shell input text "paired"; sleep 2; on "$P" nokeys
  on "$P" tap "Install Atube $ver on TV" 15 || return 1
  on "$P" seen 'text="Sending|text="Sent' 30 || return 1
  on "$T" tap "Update" 60 || on "$T" tap "Install" 5 || return 1
  local after=""; for _ in $(seq 1 30); do after=$($T shell dumpsys package $PKG | grep -m1 lastUpdateTime); [ "$after" != "$before" ] && break; sleep 2; done
  [ "$after" != "$before" ] || { echo "  the TV never installed it"; return 1; }
  echo "  TV:$after"
  on "$T" prefs; on "$P" prefs
}
# Screenshots of the main screens, signed out, for before/after comparisons: SHOTS=before scripts/e2e.sh shots
# (0.11's labels and the redesign's both work). Then at 200 % text and as the 12.3-inch monitor (1920x720, 240 dpi).
case_shots() {
  local d="$OUT/${SHOTS:-after}"; mkdir -p "$d"
  snap() { sleep "${2:-2}"; $A exec-out screencap -p > "$d/$1.png"; echo "  $1"; }
  any() { # the first label on screen, exactly; else a content-desc that starts with one ("Notifications, 3 new")
    local l m; for l in "$@"; do ui | grep -qF -e "text=\"$l\"" -e "content-desc=\"$l\"" && { tap "$l" 1; return; }; done
    for l in "$@"; do m=$(ui | grep -oE "content-desc=\"$l[^\"]*\"" | head -1 | sed -E 's/^content-desc="//; s/"$//'); [ -n "$m" ] && { tap "$m" 1; return; }; done
    echo "  none of: $*"; return 1
  }
  hold() { $A shell input swipe "$1" "$2" "$1" "$2" 900; } # a long-press
  # three channels on the phone, so Home and Subscriptions have a feed
  $A shell am force-stop $PKG
  echo '[{"id":"UCSMOQeBJ2RAnuFungnQOxLg","name":"Blender","avatar":null},{"id":"UCsXVk37bltHxD1rDPwtNM8Q","name":"Kurzgesagt – In a Nutshell","avatar":null},{"id":"UCHnyfMqiRRG1u-2MsSQLbXA","name":"Veritasium","avatar":null}]' \
    | $A shell "run-as $PKG sh -c 'cat > files/subs.json'"
  settings() { any Settings && return; any Account && sleep 2 && snap "account$1" && any Settings; }
  screens() { # $1 = name suffix, $2 = all screens (1) or the main ones
    fresh; sleep 12; snap "home$1"
    open "$BBB"; playing; $A shell input keyevent KEYCODE_MEDIA_PAUSE; sleep 1; controls; snap "player$1" 1
    if [ "$2" = 1 ]; then
      tap "Player settings" && snap "player-menu$1"; $A shell input keyevent KEYCODE_BACK; sleep 1
      local s; s=$($A shell wm size | grep -oE '[0-9]+x[0-9]+' | tail -1); local w=${s%x*} h=${s#*x}
      $A shell input swipe $((w/2)) $((h*85/100)) $((w/2)) $((h*40/100)) 400; snap "player-details$1"
      controls; tap "Fullscreen" && snap "fullscreen$1" 3; $A shell input keyevent KEYCODE_BACK; sleep 2
      controls; tap "Minimize" && snap "mini$1" 2
    fi
    tabs; settings "$1" && snap "settings$1"
    if [ "$2" = 1 ]; then
      any Appearance && snap "settings-appearance$1"; tabs
      any Subscriptions && snap "subs$1" 6
      any You Library && snap "you$1"
      any History "View all" && snap "history$1" 4; tabs
      any Downloads && snap "downloads$1"
      any Notifications && snap "notifications$1" 6; tabs; any Home
      any Search && sleep 1 && $A shell input text blender && snap "search-typing$1" 3
      $A shell input keyevent KEYCODE_ENTER; snap "search-results$1" 8
      hold $((w/2)) $((h*45/100)); snap "item-menu$1"; tabs
    fi
  }
  screens "" 1
  $A shell settings put system font_scale 2.0; screens "-font200" 0; $A shell settings put system font_scale 1.0
  $A shell wm size 1920x720; $A shell wm density 240; screens "-monitor" 0; $A shell wm size reset; $A shell wm density reset
  ls "$d" | wc -l | xargs echo "  screenshots in $d:"
}

case_car() { # the car's media app lists the Subscriptions feed and plays a video from it
  local U="--user 10" # Android Automotive runs apps as the Driver user
  $A shell cmd car_service emulate-driving-state park
  $A shell am force-stop $U $PKG
  echo '[{"id":"UCSMOQeBJ2RAnuFungnQOxLg","name":"Blender","avatar":null}]' | $A shell "run-as $PKG --user 10 sh -c 'mkdir -p files; cat > files/subs.json'"
  $A shell am force-stop $U com.android.car.media; $A logcat -c
  $A shell am start $U -a android.car.intent.action.MEDIA_TEMPLATE --es android.car.intent.extra.MEDIA_COMPONENT $PKG/.PlayerService >/dev/null
  seen 'text="Subscriptions"' 15 && seen 'text="Blender"' 20 || return 1
  # the first row's title (lower rows can sit under the car's now-playing bar)
  local b; b=$(ui | tr '>' '\n' | grep -E 'text="[^"]{6,}"' | grep -vF 'text="Subscriptions"' | grep -oE 'bounds="[^"]+"' | head -1 | grep -oE '[0-9]+' | tr '\n' ' ')
  set -- $b; $A shell input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 ))
  playing 15
}

# Safety: video plays only while PARKED. Switching to DRIVE must pause it at once, and nothing may start it again
# (media keys, the car's media app, Atube's own controls) until the car is PARKED again.
case_driving() {
  local U="--user 10"
  gear() { $A shell cmd car_service emulate-driving-state "$1"; }
  gear park; sleep 2
  $A shell am force-stop $U $PKG; $A logcat -c
  $A shell am start $U -a android.intent.action.VIEW -d "$BBB" -n $PKG/.Main >/dev/null
  playing 20 || return 1
  $A logcat -d -s Atube:I | grep -q 'driving=false' || { echo "  Atube never saw PARKED"; return 1; }
  echo "  PARKED: playing"

  gear drive; local i
  for i in $(seq 1 10); do [ "$(state)" != "state=PLAYING(3)" ] && break; sleep 0.2; done
  [ "$(state)" = "state=PLAYING(3)" ] && { echo "  still playing 2 s after DRIVE"; return 1; }
  echo "  DRIVE: $(state) after <= $(( i * 200 )) ms"

  local top; top=$($A shell dumpsys activity activities | grep -m1 topResumedActivity)
  if echo "$top" | grep -qi blocking; then echo "  DRIVE: the system covers Atube with its blocking screen"
  else # Atube still visible: its play button must be disabled
    ui | grep -F 'content-desc="Play"' | grep -q 'enabled="false"' || { echo "  DRIVE: Play is not disabled ($top)"; return 1; }
    echo "  DRIVE: Play button disabled"
  fi
  $A shell input keyevent KEYCODE_MEDIA_PLAY; sleep 3
  [ "$(state)" = "state=PLAYING(3)" ] && { echo "  DRIVE: a media key started playback"; return 1; }
  $A shell cmd media_session dispatch play >/dev/null 2>&1; sleep 3
  [ "$(state)" = "state=PLAYING(3)" ] && { echo "  DRIVE: the media session started playback"; return 1; }
  echo "  DRIVE: play refused ($(state))"

  gear park; sleep 2
  $A shell input keyevent KEYCODE_MEDIA_PLAY
  playing 10 || { echo "  PARKED again: play refused"; return 1; }
  echo "  PARKED again: playing"
}

PASS=0; FAIL=0; SKIP=0
# NOINSTALL=1 keeps what is installed (perf on a release APK: debug builds run without their compiled code)
[ -n "${NOINSTALL:-}" ] || $A install -r -g "app/build/outputs/apk/debug/app-$($A shell getprop ro.product.cpu.abi | tr -d '\r')-debug.apk" >/dev/null || { echo "install failed"; exit 1; }
prefs # defaults (480p) for the cases that don't set their own
for c in ${@:-play quality subtitles sleep background gestures search comments sponsor ytmp3 ytvideo dlpause takeout advanced theme signin account nav menu queue closeundo frame transcript newest live lyrics channel select foryou watchtime backup offline saved localsearch autoclear labels mix shorts size alerts highlight perf}; do run "$c"; done
echo "passed $PASS, failed $FAIL, skipped $SKIP"
[ "$FAIL" -eq 0 ]
