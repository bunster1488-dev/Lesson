#!/usr/bin/env bash
set -euo pipefail

TZ=Europe/Chisinau date '+%F %H:%M:%S %Z'
printf '\nMemory and swap\n'
free -h
printf '\nOne-second CPU, swap and I/O sample\n'
vmstat 1 2 | awk 'NR == 2 || NR == 4'
printf '\nDisk capacity and inodes\n'
df -h / /mnt/data
df -i / /mnt/data
findmnt -T / -no SOURCE,FSTYPE,TARGET
findmnt -T /mnt/data -no SOURCE,FSTYPE,TARGET
printf '\nDevelopment processes and browser memory\n'
ps -eo comm=,rss=,args= | awk '
    $1 ~ /^(java|javaw)$/ { java++ }
    $1 == "java" && $0 ~ /GradleWrapperMain|GradleDaemon/ { gradle++ }
    $1 ~ /^qemu-system-/ && $0 ~ / -avd / { emulator++ }
    $1 ~ /chrome|chromium|firefox|brave/ { browsers++; rss += $2 }
    END {
        printf "Java %d, Gradle %d, Android emulators %d, browsers %d (RSS sum %.1f GiB)\n",
            java, gradle, emulator, browsers, rss / 1048576
    }'
for metric in cpu memory io; do
    path="/proc/pressure/$metric"
    if [[ -r "$path" ]]; then
        printf '\n%s pressure\n' "$metric"
        cat "$path"
    fi
done
for path in /sys/class/thermal/thermal_zone*/type; do
    [[ -r "$path" ]] || continue
    name=$(cat "$path")
    case "$name" in
        x86_pkg_temp|TCPU)
            awk -v name="$name" '{ printf "%s %.1f °C\n", name, $1 / 1000 }' "${path%type}temp"
            ;;
    esac
done
