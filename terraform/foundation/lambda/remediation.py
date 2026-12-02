"""aulara-remediation — invoked by SNS (topic aulara-alerts) when a CloudWatch alarm fires.

1. RECORDS the incident (always): DynamoDB `aulara-incidents` + a JSON report in S3 (incidents/ prefix).
2. REMEDIATES (only when REMEDIATION_ENABLED=true and the alarm is a node-CPU alarm): raises the desired
   size of the cluster's managed node group by one, bounded by MAX_NODES, at most once per COOLDOWN_MINUTES
   (the cooldown is stored in DynamoDB). Keep it disabled when the Cluster Autoscaler runs — both would
   change the node group size.
Runs with the AWS Academy LabRole; only touches resources named in its environment.
"""
import datetime
import json
import os
import uuid

import boto3

ddb = boto3.resource("dynamodb").Table(os.environ["INCIDENTS_TABLE"])
s3 = boto3.client("s3")
eks = boto3.client("eks")


def _now():
    return datetime.datetime.now(datetime.timezone.utc)


def _record(alarm, action):
    now = _now()
    incident = {
        "pk": "INCIDENT#" + now.strftime("%Y-%m-%d"),
        "sk": now.isoformat() + "#" + str(uuid.uuid4()),
        "alarm": alarm.get("AlarmName", "?"),
        "state": alarm.get("NewStateValue", "?"),
        "reason": alarm.get("NewStateReason", "")[:1000],
        "metric": (alarm.get("Trigger") or {}).get("MetricName", "?"),
        "action": action,
    }
    ddb.put_item(Item=incident)
    s3.put_object(Bucket=os.environ["REPORT_BUCKET"],
                  Key="incidents/%s/%s.json" % (now.strftime("%Y/%m/%d"), incident["sk"].replace(":", "-")),
                  Body=json.dumps({"incident": incident, "alarm": alarm}, indent=2).encode(),
                  ContentType="application/json", ServerSideEncryption="AES256")
    return incident


def _cooldown_active():
    item = ddb.get_item(Key={"pk": "REMEDIATION", "sk": "last-scale-out"}).get("Item")
    if not item:
        return False
    last = datetime.datetime.fromisoformat(item["at"])
    return _now() - last < datetime.timedelta(minutes=int(os.environ.get("COOLDOWN_MINUTES", "30")))


def _scale_out():
    cluster = os.environ["CLUSTER_NAME"]
    groups = eks.list_nodegroups(clusterName=cluster).get("nodegroups", [])
    if not groups:
        return "no node group (cluster down?)"
    ng = groups[0]
    cfg = eks.describe_nodegroup(clusterName=cluster, nodegroupName=ng)["nodegroup"]["scalingConfig"]
    cap = min(int(os.environ.get("MAX_NODES", "4")), cfg["maxSize"])
    if cfg["desiredSize"] >= cap:
        return "already at the bound (%d nodes)" % cfg["desiredSize"]
    if _cooldown_active():
        return "cooldown active"
    eks.update_nodegroup_config(clusterName=cluster, nodegroupName=ng,
                                scalingConfig={"minSize": cfg["minSize"], "maxSize": cfg["maxSize"],
                                               "desiredSize": cfg["desiredSize"] + 1})
    ddb.put_item(Item={"pk": "REMEDIATION", "sk": "last-scale-out", "at": _now().isoformat()})
    return "node group %s scaled %d -> %d" % (ng, cfg["desiredSize"], cfg["desiredSize"] + 1)


def handler(event, _context):
    results = []
    for rec in event.get("Records", []):
        alarm = json.loads(rec["Sns"]["Message"])
        action = "recorded only"
        if (os.environ.get("REMEDIATION_ENABLED") == "true" and alarm.get("NewStateValue") == "ALARM"
                and "node-cpu" in alarm.get("AlarmName", "")):
            try:
                action = _scale_out()
            except Exception as exc:  # record the failure, never lose the incident
                action = "remediation failed: %s" % exc
        results.append(_record(alarm, action))
    return {"incidents": len(results)}
