#!/usr/bin/env bash
# Keyless-only hosted runner. Run in an already-created private mount/PID/network namespace.
set -euo pipefail
[[ $# == 15 && "$EUID" == 0 ]]
enclosure=$1 home=$2 fifo=$3 src=$4 j21=$5 j25=$6 uid=$7 gid=$8 run=$9
shift 9
[[ "$uid" =~ ^[1-9][0-9]{0,6}$ && "$gid" =~ ^[0-9]{1,7}$ && "$run" =~ ^[a-f0-9]{16}$ ]]
for p in "$enclosure" "$home" "$fifo" "$src" "$j21" "$j25"; do
  [[ "$p" == /* && "$p" != / && -d "$p" && "$(realpath -e -- "$p")" == "$p" ]]
done
mount --make-rprivate /
mount --bind "$enclosure" "$enclosure"
mount -o remount,bind,ro,nosuid,nodev "$enclosure"
ro() {
  mount --bind "$1" "$enclosure/$2"
  mount -o remount,bind,ro,nosuid,nodev "$enclosure/$2"
}
for d in usr proc dev dev/shm etc etc/fonts tmp work bridge observer jdk21 jdk25; do
  [[ -d "$enclosure/$d" && ! -L "$enclosure/$d" ]]
done
for d in null zero urandom; do
  [[ -f "$enclosure/dev/$d" && ! -L "$enclosure/dev/$d" ]]
  mount --bind "/dev/$d" "$enclosure/dev/$d"
done
mount -t tmpfs -o mode=1777,nosuid,nodev,noexec,size=128m tmpfs "$enclosure/dev/shm"
mount -t tmpfs -o mode=1777,nosuid,nodev,noexec,size=512m tmpfs "$enclosure/tmp"
mount -t proc -o ro,nodev,nosuid,noexec proc "$enclosure/proc"
ro /usr usr
if [[ -d /etc/fonts ]]; then ro /etc/fonts etc/fonts; fi
ro "$src" observer
ro "$j21" jdk21
ro "$j25" jdk25
ro "$fifo" bridge
mount --bind "$home" "$enclosure/work"
mount -o remount,bind,nosuid,nodev "$enclosure/work"
cd "$enclosure"
exec /usr/sbin/chroot . /usr/bin/setpriv --reuid "$uid" --regid "$gid" --clear-groups \
  --bounding-set=-all --inh-caps=-all --ambient-caps=-all --no-new-privs \
  /usr/bin/env -i PATH=/jdk21/bin:/usr/bin:/usr/sbin LANG=C.UTF-8 HOME=/work \
  /usr/bin/python3 -IB /observer/qa/enrichment-single-isolated/inside.py "$run" "$@"
