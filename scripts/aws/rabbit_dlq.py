"""Export / republish the dead-letter queue through the RabbitMQ management API.

Used by backup.sh (export) and restore.sh (republish). Called through lib.sh `with_rabbit_api`, which
port-forwards the API and passes RABBIT_API / RABBIT_USER / RABBIT_PASS in the environment (credentials are
never on a command line).

  export <file>     peek every DLQ message (ackmode=ack_requeue_true: the messages STAY in the queue) and
                    write them as JSON; exits 1 if fewer messages were read than the queue holds
  republish <file>  publish each exported message back to the dead-letter exchange with its original
                    routing key (= its original queue name), so it lands in the DLQ again for operator
                    replay, with its headers (x-death, correlation id) preserved
"""
import base64
import json
import os
import sys
import urllib.request

API = os.environ["RABBIT_API"]
AUTH = "Basic " + base64.b64encode(f"{os.environ['RABBIT_USER']}:{os.environ['RABBIT_PASS']}".encode()).decode()
DLQ = os.environ.get("DLQ_NAME", "tutoring.events.dlq")
DLX = os.environ.get("DLX_NAME", "tutoring.events.dlx")


def call(method, path, body=None):
    data = json.dumps(body).encode() if body is not None else None
    req = urllib.request.Request(API + path, data=data, method=method,
                                 headers={"Authorization": AUTH, "Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=60) as resp:
        return json.loads(resp.read() or b"null")


def export(path):
    depth = call("GET", "/api/queues/%2F/" + DLQ).get("messages", 0)
    msgs = call("POST", "/api/queues/%2F/" + DLQ + "/get",
                {"count": max(depth, 1), "ackmode": "ack_requeue_true", "encoding": "auto"}) if depth else []
    with open(path, "w", encoding="utf-8") as f:
        json.dump({"queue": DLQ, "depth_at_export": depth, "messages": msgs}, f)
    print(f"{len(msgs)} of {depth} DLQ messages exported")
    if len(msgs) < depth:
        sys.exit(1)


def republish(path):
    with open(path, encoding="utf-8") as f:
        msgs = json.load(f)["messages"]
    routed = 0
    for m in msgs:
        r = call("POST", "/api/exchanges/%2F/" + DLX + "/publish",
                 {"properties": m.get("properties", {}), "routing_key": m["routing_key"],
                  "payload": m["payload"], "payload_encoding": m.get("payload_encoding", "string")})
        routed += 1 if r.get("routed") else 0
    print(f"{routed} of {len(msgs)} DLQ messages republished")
    if routed < len(msgs):
        sys.exit(1)


if __name__ == "__main__":
    {"export": export, "republish": republish}[sys.argv[1]](sys.argv[2])
