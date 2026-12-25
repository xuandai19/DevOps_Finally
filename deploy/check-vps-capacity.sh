#!/usr/bin/env bash
# Read-only preflight for the compact 2 vCPU / 6 GB RAM / 40 GB disk profile.
set -euo pipefail

MIN_MEMORY_KIB=5767168 # 5.5 GiB: leave a small tolerance for provider reporting.
MIN_DISK_KIB=8388608   # 8 GiB free before image pull and first deployment.

memory_kib="$(awk '/MemTotal:/ { print $2 }' /proc/meminfo)"
disk_kib="$(df -Pk . | awk 'NR == 2 { print $4 }')"
cpu_count="$(getconf _NPROCESSORS_ONLN)"

printf 'VPS detected: %s vCPU, %s MiB RAM, %s GiB free disk\n' \
  "$cpu_count" "$((memory_kib / 1024))" "$((disk_kib / 1024 / 1024))"

if [ "$memory_kib" -lt "$MIN_MEMORY_KIB" ]; then
  echo 'ERROR: VPS has less than 5.5 GiB usable RAM; do not deploy this compact profile.' >&2
  exit 1
fi
if [ "$disk_kib" -lt "$MIN_DISK_KIB" ]; then
  echo 'ERROR: less than 8 GiB free disk. Remove unused Docker data or enlarge disk first.' >&2
  exit 1
fi
if [ "$cpu_count" -lt 2 ]; then
  echo 'ERROR: VPS has fewer than 2 vCPU.' >&2
  exit 1
fi

echo 'Capacity preflight OK.'
