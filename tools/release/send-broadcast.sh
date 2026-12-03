#!/usr/bin/env bash
# Send ONE broadcast message to every running desktop on a site, or clear it.
#
#   tools/release/send-broadcast.sh <namespace> "<text>"     # e.g. dev "VCell 8.1 stops working on ..."
#   tools/release/send-broadcast.sh <namespace> clear        # remove the current broadcast
#
# How it reaches desktops: a JMS TextMessage with JMSType BroadcastMessage on topic clientStatus of the activemqint
# broker -> vcell-api's ClientTopicMessageCollector -> RestEventService (keeps ONE broadcast per api pod until
# "clear" or a pod restart) -> v0 /api/v0/events -> the desktop. 8.1 and master-line desktops show it as a modal
# info dialog, at once and again at every fresh login while it is set (not on Reconnect). Guests whose /events
# polling fails never see it. The URL in it cannot be clicked. Rehearsed on dev 2026-12-03 with an 8.1.9.03 desktop.
#
# The broker's bundled "activemq producer" cannot set the JMS type, so a STOMP frame is sent from inside the broker
# pod (ActiveMQ maps the STOMP "type" header to JMSType; no content-length header -> a TextMessage).
# Prod requires the lead architect's permission (docs/RELEASING.md).
set -euo pipefail
NS=${1:?namespace (dev|stage|prod)}; TEXT=${2:?text, or "clear"}
export KUBECONFIG=${KUBECONFIG:-$HOME/.kube/kubeconfig_vxrails.yaml}
POD=$(kubectl -n "$NS" get pods -o name | grep '^pod/activemqint-' | head -1)
[ -n "$POD" ] || { echo "no activemqint pod in namespace $NS" >&2; exit 1; }
echo "sending to $NS ($POD): $TEXT"
kubectl -n "$NS" exec -i "${POD#pod/}" -- python - "$TEXT" <<'PY'
import socket, sys
text = sys.argv[1]
s = socket.create_connection(("127.0.0.1", 61613), 10)
def frame(cmd, headers, body=""):
    return cmd + "\n" + "".join("%s:%s\n" % kv for kv in headers) + "\n" + body + "\x00"
def recv():
    buf = ""
    while "\x00" not in buf:
        chunk = s.recv(4096)
        if not chunk: break
        buf += chunk
    return buf
s.sendall(frame("CONNECT", [("accept-version", "1.0,1.1,1.2"), ("host", "localhost")]))
print(recv().split("\n")[0])
s.sendall(frame("SEND", [("destination", "/topic/clientStatus"), ("type", "BroadcastMessage"), ("receipt", "r1")], text))
print(recv().split("\n")[0])
s.sendall(frame("DISCONNECT", [("receipt", "r2")]))
print(recv().split("\n")[0])
s.close()
PY
