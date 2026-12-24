#!/system/bin/sh
# Copyright (C) 2026 Igor Krauch. SPDX-License-Identifier: GPL-3.0-or-later
# This script probes Root access or runs a session controlled by USE and STOP.
PATH=/system/bin:/system/xbin
export PATH
unset LD_PRELOAD LD_LIBRARY_PATH ENV
umask 077
iptables_wait=2

fail() {
    printf 'ERROR %s\n' "$*"
    exit 1
}

valid_interface() {
    case "$1" in
        -) return 0 ;;
        ""|lo|[!a-zA-Z0-9]*|*[!a-zA-Z0-9_.-]*) return 1 ;;
    esac
    [ "${#1}" -le 15 ]
}

valid_port() {
    case "$1" in ""|*[!0-9]*) return 1 ;; esac
    [ "${#1}" -le 5 ] && [ "$1" -ge 1 ] && [ "$1" -le 65535 ]
}

get_command() {
    IFS=' ' read -r command interface extra || return 1
    if [ "$command" = STOP ] && [ -z "$interface$extra" ]; then
        exit 0
    fi
    [ "$command" = USE ] && [ -z "$extra" ] && valid_interface "$interface" ||
        fail PROTOCOL
}

ipt() { iptables -w "$iptables_wait" -t mangle "$@"; }

# Use the root manager's BusyBox when the system image omits a tool.
root_tool() {
    if command -v "$1" >/dev/null 2>&1; then
        "$@"
    elif [ -x /data/adb/magisk/busybox ]; then
        /data/adb/magisk/busybox "$@"
    elif [ -x /data/adb/ksu/bin/busybox ]; then
        /data/adb/ksu/bin/busybox "$@"
    else
        return 127
    fi
}

try_ipt() {
    if ipt "$@" 2>"$work/iptables.err"; then
        return 0
    else
        ipt_status=$?
    fi
    cat "$work/iptables.err" >&2
    if [ "$ipt_status" = 4 ] &&
        grep -Fq 'Another app is currently holding the xtables lock' "$work/iptables.err"; then
        return 4
    fi
    return 1
}

queue_row() {
    root_tool awk -v number="$queue" '$1 == number { print; exit }' /proc/net/netfilter/nfnetlink_queue
}

show_engine_error() {
    # Only initialization errors are emitted. Per-packet engine debug is disabled.
    tail -n 5 "$work/engine.log" | sed 's/^/DETAIL /'
}

cleanup() {
    result=$?
    trap - EXIT
    trap '' HUP INT TERM
    failed=
    if [ -n "$out_hook" ]; then
        ipt -D OUTPUT -j "$out" || failed=1
    fi
    if [ -n "$in_hook" ]; then
        ipt -D INPUT -j "$in" || failed=1
    fi
    if [ -n "$udp_hook" ]; then
        ipt -D OUTPUT -j "$udp" || failed=1
    fi
    for chain in $owned_chains; do
        ipt -F "$chain" || failed=1
    done
    for chain in $owned_chains; do
        ipt -X "$chain" || failed=1
    done
    if [ -n "$child" ]; then
        if kill -0 "$child" 2>/dev/null; then
            kill -TERM "$child" 2>/dev/null || :
            sleep 0.2
            kill -KILL "$child" 2>/dev/null || :
        fi
        wait "$child" 2>/dev/null || :
    fi
    if [ -n "$work" ]; then
        rm -rf -- "$work" || failed=1
    fi
    if [ -n "$failed" ]; then
        printf 'ERROR CLEANUP\n'
        exit 1
    fi
    printf 'CLEAN\n'
    exit "$result"
}

set_chain_interface() {
    chain=$1
    rule_number=$2
    previous=$3
    [ "$previous" = "$next" ] && return 0
    if [ "$next" = - ]; then
        try_ipt -D "$chain" "$rule_number"
        return $?
    fi
    shift 3
    if [ "$previous" = - ]; then
        set -- -A "$chain" "$@"
    else
        set -- -R "$chain" "$rule_number" "$@"
    fi
    try_ipt "$@"
}

set_interface() {
    next=$1
    if [ "$next" != - ] && [ ! -e "/sys/class/net/$next" ]; then
        next=-
    fi
    # Record each successful change so a retry can resume after a partial update.
    set --
    if [ -n "$app_uids" ]; then
        set -- -j "$app_gate"
    else
        set -- -j NFQUEUE --queue-num "$queue" --queue-bypass
    fi
    if [ -n "$scan_ports" ]; then
        set -- --sport "$scan_ports" -m owner --uid-owner "$owner" "$@"
    fi
    set_chain_interface "$out" 1 "$out_iface" -o "$next" -p tcp --dport "$rule_ports" \
        -m mark ! --mark "$mark/$mark" "$@" || return $?
    out_iface=$next
    set --
    if [ -n "$scan_ports" ]; then
        set -- --dport "$scan_ports"
    elif [ -n "$app_uids" ]; then
        set -- -m conntrack --ctdir REPLY -m connmark --mark "$app_connmark"
    fi
    set_chain_interface "$in" 1 "$in_iface" -i "$next" -p tcp --sport "$rule_ports" \
        --tcp-flags SYN,ACK SYN,ACK "$@" -m mark ! --mark "$mark/$mark" \
        -j NFQUEUE --queue-num "$queue" --queue-bypass || return $?
    in_iface=$next
    if [ "$datagrams" = 1 ]; then
        # These profiles only act on outgoing QUIC and Discord/STUN.
        if [ -n "$app_uids" ]; then
            set -- -j "$app_gate"
        else
            set -- -j NFQUEUE --queue-num "$queue" --queue-bypass
        fi
        set_chain_interface "$udp" 2 "$udp_iface" -o "$next" -p udp --dport "$udp_rule_ports" \
            ! -d 224.0.0.0/3 -m mark ! --mark "$mark/$mark" "$@" || return $?
        udp_iface=$next
    fi
    active=$next
}

read_counters() {
    if [ -n "$app_uids" ]; then
        try_ipt -xnvL "$app_queue"
        return $?
    fi
    try_ipt -xnvL "$out" || return $?
    if [ "$datagrams" = 1 ]; then
        try_ipt -xnvL "$udp" || return $?
    fi
}

setup_app_filter() {
    app_gate="IGR${owner}A"
    app_queue="IGR${owner}Q"
    ipt -N "$app_gate" || fail APP_FILTER
    owned_chains="$owned_chains $app_gate"
    ipt -N "$app_queue" || fail APP_FILTER
    owned_chains="$owned_chains $app_queue"

    # Reserve a fresh tag for this session and leave existing connection marks alone.
    # Match the reply only if the original SYN was sent by a selected UID.
    {
        printf '*mangle\n'
        printf '%s\n' "-A $app_queue -p tcp --syn -m conntrack --ctdir ORIGINAL -m connmark --mark 0 -j CONNMARK --set-xmark $app_connmark/0xffffffff"
        printf '%s\n' "-A $app_queue -j NFQUEUE --queue-num $queue --queue-bypass"
        for app_uid in $app_uids; do
            printf '%s\n' "-A $app_gate -m owner --uid-owner $app_uid -g $app_queue"
        done
        printf 'COMMIT\n'
    } > "$work/app-filter.rules" || fail APP_FILTER
    iptables-restore --noflush -w "$iptables_wait" < "$work/app-filter.rules" || fail APP_FILTER
}

report() {
    if [ "$active" = - ]; then
        printf 'STATE - 0 0\n'
    else
        counters=$(read_counters) || {
            [ "$?" = 4 ] || fail FIREWALL
            printf 'FIREWALL_BUSY COUNTERS\n'
            return 0
        }
        sequence=
        if [ -n "$scan_ports" ]; then
            # The NFQUEUE sequence confirms that the queue received traffic.
            set -- $(queue_row)
            case "$8" in ""|*[!0-9]*) fail QUEUE_LOST ;; esac
            sequence=" $8"
        fi
        printf '%s\n' "$counters" | root_tool awk -v iface="$active" -v sequence="$sequence" \
            '$3 == "NFQUEUE" { packets+=$1; bytes+=$2; seen=1 }
             END { if (!seen) exit 1; printf "STATE %s %.0f %.0f%s\n", iface, packets, bytes, sequence }' || fail FIREWALL
    fi
}

[ "$(id -u)" = 0 ] || fail SU_REQUIRED
[ "$#" -ge 4 ] || fail PROTOCOL
operation=$1 apk=$2 engine=$3 owner=$4
shift 4
case "$owner" in ""|*[!0-9]*) fail PROTOCOL ;; esac
[ "${#owner}" -le 9 ] && [ "$owner" -ge 10000 ] || fail PROTOCOL
case "$apk" in /data/app/*/base.apk) ;; *) fail PACKAGE ;; esac
case "$engine" in "${apk%/*}"/lib/*/libnfqws2_root.so) ;; *) fail PACKAGE ;; esac
[ -r "$apk" ] && [ -x "$engine" ] || fail PACKAGE
out="IGR${owner}O" in="IGR${owner}I" udp="IGR${owner}U"
scan_ports= app_uids= app_connmark=
queue=$((27100 + owner % 256))
work= child= owned_chains= out_hook= in_hook= udp_hook= active=- out_iface=- in_iface=- udp_iface=-
trap cleanup EXIT
trap 'exit 1' HUP INT TERM
selinux=$(getenforce 2>/dev/null) || selinux=Unknown
printf 'ROOT %s\n' "$selinux"
command -v iptables >/dev/null 2>&1 || fail FIREWALL
if [ "$operation" = probe ]; then
    [ "$#" -eq 0 ] || fail PROTOCOL
    printf 'PROBE_OK\n'
    exit 0
fi
if [ "$operation" = scan ]; then
    [ "$#" -ge 10 ] || fail PROTOCOL
    slot=$1 scan_first=$2 scan_last=$3
    shift 3
    case "$slot" in [1-5]) ;; *) fail PROTOCOL ;; esac
    valid_port "$scan_first" && valid_port "$scan_last" &&
        [ "$scan_first" -ge 1024 ] && [ "$((scan_last - scan_first))" -eq 63 ] || fail PROTOCOL
    # The app holds these sockets for the lifetime of the scan rules.
    scan_ports="$scan_first:$scan_last"
    iptables_wait=5
    out="IGR${owner}S${slot}O"
    in="IGR${owner}S${slot}I"
    queue=$((30000 + (owner % 256) * 5 + slot - 1))
elif [ "$operation" = scoped ]; then
    [ "$#" -ge 9 ] || fail PROTOCOL
    case "$1" in ""|,*|*,|*,,*|*[!0-9,]*) fail APP_FILTER ;; esac
    case "$2" in
        0x49[0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f][0-9a-f]) app_connmark=$2 ;;
        *) fail PROTOCOL ;;
    esac
    app_uids=$(printf '%s' "$1" | tr ',' ' ') || fail APP_FILTER
    for app_uid in $app_uids; do
        [ "${#app_uid}" -le 10 ] && [ "$app_uid" -ge 10000 ] && [ "$app_uid" -le 2147483647 ] ||
            fail APP_FILTER
    done
    shift 2
elif [ "$operation" != run ]; then
    fail PROTOCOL
fi
[ "$#" -ge 7 ] || fail PROTOCOL
first_port=$1 last_port=$2 first_udp_port=$3 last_udp_port=$4 guard=$5 datagrams=$6
shift 6
case "$guard$datagrams" in 00|01|10|11) ;; *) fail PROTOCOL ;; esac
[ -z "$scan_ports" ] || [ "$datagrams" = 0 ] || fail PROTOCOL
valid_port "$first_port" && valid_port "$last_port" && [ "$first_port" -le "$last_port" ] || fail PROTOCOL
valid_port "$first_udp_port" && valid_port "$last_udp_port" &&
    [ "$first_udp_port" -le "$last_udp_port" ] || fail PROTOCOL
engine_ports=$first_port rule_ports=$first_port
if [ "$first_port" -ne "$last_port" ]; then
    engine_ports="$first_port-$last_port"
    rule_ports="$first_port:$last_port"
fi
udp_rule_ports=$first_udp_port
if [ "$first_udp_port" -ne "$last_udp_port" ]; then
    udp_rule_ports="$first_udp_port:$last_udp_port"
fi
[ -z "$scan_ports" ] || printf 'SCAN_WAIT\n'
get_command || exit 0
work=$(root_tool mktemp -d "/data/misc/igareck-nfq-$owner.XXXXXXXX") || fail WORKSPACE

# nfqws2 drops root before reading Lua. Give the Android nobody group
# read-only access to its recipe, leaving the root supervisor as owner.
stage_lua() {
    target="$work/${1##*/}"
    root_tool unzip -p "$apk" "assets/$1" > "$target" && [ -s "$target" ] || fail PACKAGE
    root_tool chgrp 9999 "$target" && chmod 0440 "$target" || fail WORKSPACE
}

root_tool chgrp 9999 "$work" && chmod 0710 "$work" || fail WORKSPACE
stage_lua root/zapret-lib.lua
stage_lua root/zapret-antidpi.lua
if [ "$guard" = 1 ]; then
    stage_lua nfqws2/igareck-actual-tls.lua
    set -- "--lua-init=@$work/igareck-actual-tls.lua" "$@"
fi
if [ -r /proc/net/netfilter/nfnetlink_queue ] && [ -n "$(queue_row)" ]; then
    fail QUEUE_BUSY
fi
mark=0x20000000

# The APK catalogue supplies the remaining Lua init and desync arguments.
set -- --uid=9999:9999,3003 "--qnum=$queue" "--fwmark=$mark" --bind-fix4 \
    "--lua-init=@$work/zapret-lib.lua" "--lua-init=@$work/zapret-antidpi.lua" \
    "--filter-tcp=$engine_ports" --filter-l7=tls "$@"
"$engine" "$@" --dry-run > "$work/engine.log" 2>&1 || { show_engine_error; fail ENGINE_CONFIG; }
# Prevent core dumps and keep the engine separate from the control pipe.
ulimit -c 0
"$engine" "$@" < /dev/null > "$work/engine.log" 2>&1 &
child=$!
for attempt in 1 2 3 4 5 6 7 8 9 10 11 12 13 14 15 16 17 18 19 20; do
    kill -0 "$child" 2>/dev/null || { show_engine_error; fail NFQUEUE; }
    if [ -r /proc/net/netfilter/nfnetlink_queue ] && [ -n "$(queue_row)" ]; then
        break
    fi
    sleep 0.1
done
[ -r /proc/net/netfilter/nfnetlink_queue ] && [ -n "$(queue_row)" ] ||
    { show_engine_error; fail NFQUEUE; }
# Don't attach rules to a queue whose full-buffer fallback could not be enabled.
sleep 0.1
kill -0 "$child" 2>/dev/null || { show_engine_error; fail NFQUEUE; }
if grep -q "can't set queue flags" "$work/engine.log"; then
    fail QUEUE_FLAGS
fi

ipt -N "$out" || fail FIREWALL
owned_chains=$out
ipt -N "$in" || fail FIREWALL
owned_chains="$out $in"
if [ -n "$app_uids" ]; then
    setup_app_filter
fi
# Let Android's earlier mangle rules run before NFQUEUE returns its verdict.
ipt -A OUTPUT -j "$out" || fail FIREWALL
out_hook=1
ipt -A INPUT -j "$in" || fail FIREWALL
in_hook=1
if [ "$datagrams" = 1 ]; then
    ipt -N "$udp" || fail FIREWALL
    owned_chains="$owned_chains $udp"
    # Leave DNS alone even when the selected range includes port 53.
    ipt -A "$udp" -p udp --dport 53 -j RETURN || fail FIREWALL
    ipt -A OUTPUT -j "$udp" || fail FIREWALL
    udp_hook=1
fi
printf 'READY %s %s\n' "$queue" "$child"
while :; do
    kill -0 "$child" 2>/dev/null || fail ENGINE_EXIT
    row=$(queue_row) || fail NFQUEUE
    [ -n "$row" ] || fail QUEUE_LOST
    if set_interface "$interface"; then
        report
    else
        [ "$?" = 4 ] || fail FIREWALL
        printf 'FIREWALL_BUSY INTERFACE\n'
    fi
    get_command || break
done
