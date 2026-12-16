"""Matched decision-boundary controls. These are conditions on code, never a simulated portfolio."""
import hashlib
import json
import os
from pathlib import Path
import subprocess

LANES = {"EXPRESS":30, "MOONSHOT":50, "CORE":20, "SHITCOIN":25, "QUALITY":25, "CYCLIC":20,
         "CASHGEN":15, "DIP_HUNTER":20, "BLUECHIP":25, "MANIPULATED":20, "PROJECT_SNIPER":50, "TREASURY":15}
# Prices at the decision only. The labels are test expectations, never predictors or claims of a fill.
CASES = (
    ("early_base","LAUNCH",4,0,4,True),
    ("first_wave","LAUNCH",24.9,0,4,True),
    ("covered_pullback","CAPPED",95,9,6,True),
    ("proven_continuation","STRATEGY",190,0,5,True),
    ("measured_hour","H1",2,7,4,True),
    ("spent_high","CAPPED",108,0,4.8,False),
    ("spent_launch","LAUNCH",99,0.3,6,False),
    ("under_water","CAPPED",81,8.99,6,False),
    ("expensive","LAUNCH",4,1,104.1,False),
    ("falling","FALLING",88,0,4,False),
    ("unknown","UNKNOWN",0,0,4,False),
    ("measured_low","H1",9,1,4,False),
)


def replay(out, cp, rows):
    if not rows or len(set(r[0] for r in rows)) != len(rows):
        raise ValueError("Missing or duplicate replay identities")
    tape = "".join("\t".join(map(str,r))+"\n" for r in rows)
    proc = subprocess.run(["java","-cp",str(out/"tests.jar")+os.pathsep+cp,
        "com.lifecyclebot.engine.truth.EntryReplay9529"],input=tape, text=True, capture_output=True)
    if proc.returncode:
        raise ValueError("Kotlin comparison failed: "+proc.stderr[-1400:])
    result = [line.split("\t") for line in proc.stdout.splitlines()]
    if [r[0] for r in result] != [r[0] for r in rows] or any(len(r)!=11 for r in result):
        raise ValueError("Missing, extra or reordered production replay results")
    return result, hashlib.sha256(tape.encode()).hexdigest()


def verify(rows, result):
    if len(rows)!=144 or len(result)!=len(rows):
        raise ValueError("Require the full twelve-lane reference and negative controls")
    for x,y in zip(rows,result):
        key = x[0]
        if len(y)!=11 or any(value not in {"true","false"} for value in y[5:9]):
            raise ValueError("Invalid result "+key)
        expected = str(next(case[-1] for case in CASES if case[0] == key.split("/")[1])).lower()
        if key!=y[0] or y[5]!=expected or y[8]!=expected or y[1]!=y[4]:
            raise ValueError("Lost supported setup, admitted negative or changed forecast: "+key)
        if y[7]!=y[8] and (y[7:9]!=["true","false"] or y[6]!="true" or y[2]!=y[3]):
            raise ValueError("Unexplained change against current parent: "+key)
        changed = key.split("/")[1] in {"spent_high","spent_launch","under_water"}
        if (y[6]!=expected)!=changed:
            raise ValueError("Historical failure was not reproduced: "+key)


def exercise(out, cp, parent):
    rows=[(lane+"/"+key,lane,kind,mandate,run,room,cost,1.5,"-")
          for lane,mandate in LANES.items() for key,kind,run,room,cost,_ in CASES]
    result,digest = replay(out,cp,rows)
    if digest != "bbab0854f9dc794516c8a13bb2800a6c15cbf8a198814d99631b040c32ea58db":
        raise ValueError("The frozen replay population changed")
    verify(rows,result)
    target=out/"entry-guard.json"
    target.write_text(json.dumps(dict(parent=parent,inputs=rows,input_sha256=digest,results=result),indent=2)+"\n")
    print("Matched economic gates",len(rows),"on",len(LANES),"lanes. Historical flips",
          sum(r[5]!=r[6] for r in result),"parent flips",sum(r[7]!=r[8] for r in result),
          "unexplained 0. No phone or financial claim.",digest)
