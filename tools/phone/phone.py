import subprocess, sys, time, re, os, json, traceback, io
import xml.etree.ElementTree as ET
PKG="io.github.nikhil914.pdfapp"; ACT=PKG+"/"+PKG+".android.MainActivity"
OUT="out"; os.makedirs(OUT,exist_ok=True)
LOG=[]; shots=0; part=""; API=0
def say(*a):
    s=" ".join(map(str,a)); LOG.append(s); print(s,flush=True)
def adb(*a,t=60,raw=False):
    try: r=subprocess.run(["adb",*a],capture_output=True,timeout=t)
    except subprocess.TimeoutExpired: say("  adb timeout",a[:4]); return b"" if raw else ""
    return r.stdout if raw else (r.stdout+r.stderr).decode(errors="replace")
def sh(c,t=60): return adb("shell",c,t=t)
class N:
    def __init__(s,e):
        s.t=e.get("text") or ""; s.d=e.get("content-desc") or ""; s.p=e.get("package"); s.c=e.get("class","")
        s.b=list(map(int,re.findall(r"-?\d+",e.get("bounds","[0,0][0,0]")))); s.on=e.get("enabled")=="true"
        s.sel=e.get("selected")=="true" or e.get("checked")=="true"; s.click=e.get("clickable")=="true"
    def mid(s): return (s.b[0]+s.b[2])//2,(s.b[1]+s.b[3])//2
def tree():
    for i in range(4):
        sh("rm -f /sdcard/w.xml"); o=sh("uiautomator dump /sdcard/w.xml",40); x=sh("cat /sdcard/w.xml")
        if "<hierarchy" in x:
            try: return [N(e) for e in ET.fromstring(x[x.index("<hierarchy"):x.rindex(">")+1]).iter("node")]
            except ET.ParseError: pass
        time.sleep(1)
    say("  no tree:",o.strip()[:100]); return []
def match(n,q,exact):
    return any((v==q) if exact else (q.lower() in v.lower()) for v in (n.t,n.d) if v)
def find(q,ns=None,exact=None):
    ns=tree() if ns is None else ns
    for ex in ([True,False] if exact is None else [exact]):
        m=[n for n in ns if match(n,q,ex) and n.b[2]>n.b[0] and n.b[3]>n.b[1]]
        if m: return sorted(m,key=lambda n:(not n.on,))[0]
def has(q,wait=6,exact=None):
    end=time.time()+wait
    while True:
        n=find(q,exact=exact)
        if n: return n
        if time.time()>end: return None
def shot(name,full=False):
    global shots; shots+=1; time.sleep(.5)
    f=f"{OUT}/{part}-{shots:03d}-{name}"
    raw=adb("exec-out","screencap","-p",raw=True)
    try:
        from PIL import Image
        im=Image.open(io.BytesIO(raw)).convert("RGB"); k=(640 if im.width>im.height else 432)/im.width
        im.resize((int(im.width*k),int(im.height*k)),Image.LANCZOS).save(f+".webp",quality=70)
    except Exception as e: say("  shot failed",e)
def texts(ns=None):
    ns=tree() if ns is None else ns
    return " | ".join(dict.fromkeys((n.t or n.d).replace("\n"," ")[:60]+("" if n.on else "(off)") for n in ns if (n.t or n.d) and n.p!="com.android.systemui"))
def ok(name,cond):
    say(("  ok   " if cond else "  FAIL ")+name)
    if not cond: shot("FAIL-"+re.sub(r"\W+","_",name)[:40]); say("       screen:",texts()[:900])
    return bool(cond)
def see(q,wait=6,name=None): return ok(name or f"see '{q}'",has(q,wait))
def gone(q,name=None):
    time.sleep(.6); return ok(name or f"gone '{q}'",not find(q))
def tap(q,wait=8,exact=None,must=True):
    n=has(q,wait,exact)
    if not n:
        if must: ok(f"tap '{q}'",False); raise LookupError(q)
        return False
    x,y=n.mid(); sh(f"input tap {x} {y}"); say(f"  tap '{q}' {'' if n.on else '(off)'}"); time.sleep(.7); return True
def size():
    s=re.findall(r"(\d+)x(\d+)",sh("wm size"))[-1]; w,h=map(int,s)
    r=re.search(r"mCurrentRotation=ROTATION_(\d+)|rotation[= ](\d)",sh("dumpsys window displays | grep -i -m3 rotation"))
    d=sh("dumpsys window displays | grep -o 'cur=[0-9]*x[0-9]*' | head -1"); m=re.findall(r"\d+",d)
    return (int(m[0]),int(m[1])) if len(m)>1 else (w,h)
def at(fx,fy): w,h=size(); return int(w*fx),int(h*fy)
def swipe(a,b,c,d,ms=300): x,y=at(a,b); u,v=at(c,d); sh(f"input swipe {x} {y} {u} {v} {ms}"); time.sleep(.8)
def press(fx,fy): x,y=at(fx,fy); sh(f"input tap {x} {y}"); time.sleep(.8)
def back(how="key"):
    if how=="key": sh("input keyevent KEYCODE_BACK")
    else: w,h=size(); sh(f"input swipe 1 {h//2} {w//2} {h//2} 120")
    time.sleep(1); say(f"  back ({how})")
def typ(s): sh("input text '"+s.replace(" ","%s")+"'"); time.sleep(.6)
def top():
    o=sh("dumpsys activity activities | grep -E 'topResumedActivity|mResumedActivity|ResumedActivity' | head -1"); return o.strip()
def inapp(): return PKG+"/" in top()
def start(): sh(f"am start -W -n {ACT} -a android.intent.action.MAIN -c android.intent.category.LAUNCHER"); time.sleep(1.5)
def fresh(skip=True):
    sh(f"am force-stop {PKG}"); sh(f"pm clear {PKG}"); start()
    if skip: tap("Skip",20)
def uri(name):
    for col,end in (("_display_name",name),("_data","/storage/emulated/0/Download/"+name)):
        m=re.search(r"_id=(\d+), "+col+"="+re.escape(end)+r"\s",sh(f"content query --uri content://media/external/file --projection _id:{col}")+"\n")
        if m: return f"content://media/external/file/{m[1]}"
def view(name,flags="--grant-read-uri-permission"):
    u=uri(name); r=sh(f"am start -W -a android.intent.action.VIEW -d {u} -t application/pdf {flags} -n {ACT}"); say("  view",name,u,r.strip().replace("\n"," ")[-160:]); time.sleep(2.5)
def kb(): return "mInputShown=true" in sh("dumpsys input_method | grep mInputShown")
def keep_dismissed():
    for q in ("Got it","Not now"): 
        if find(q): tap(q,1,must=False)
def pick(*names):
    """In the system's file dialog."""
    keep_dismissed(); time.sleep(1)
    if not has(names[0],4):
        d=find("Show roots") 
        if d: x,y=d.mid(); sh(f"input tap {x} {y}"); time.sleep(1); tap("Downloads",4,must=False); time.sleep(1)
    for _ in range(4):
        if has(names[0],2): break
        swipe(.5,.75,.5,.4)
    if len(names)==1: return tap(names[0],8)
    n=has(names[0]); x,y=n.mid(); sh(f"input swipe {x} {y} {x} {y} 900"); time.sleep(1)
    for m in names[1:]: tap(m)
    shot("picker-several"); (tap("Select",3,exact=True,must=False) or tap("Open",3,must=False))
def draw(pts,ms=12):
    if API>=31:
        c=[f"input motionevent {'DOWN' if i==0 else 'MOVE'} {x} {y}" for i,(x,y) in enumerate(pts)]+[f"input motionevent UP {pts[-1][0]} {pts[-1][1]}"]
        sh("; ".join(c),90)
    else: sh(f"input swipe {pts[0][0]} {pts[0][1]} {pts[-1][0]} {pts[-1][1]} 400")
    time.sleep(.8)
def crashes():
    o=sh("logcat -b crash -d -v brief"); 
    if PKG in o or "FATAL" in o: i=o.find("FATAL"); say("  CRASH\n"+o[max(i,0):][:3500]+"\n...\n"+"\n".join(l for l in o.splitlines() if "Caused by" in l)[:1500]); shot("CRASH")
    a=sh("logcat -d -v brief -s ActivityManager:E | grep -A12 'ANR in "+PKG+"'")
    if "ANR in" in a: say("  ANR\n"+a[:2000])
    sh("logcat -b crash -c; logcat -c")
def rotate(r): sh(f"settings put system accelerometer_rotation 0; settings put system user_rotation {r}"); time.sleep(2.5)
def reset():
    sh("wm size reset; wm density reset; settings put system font_scale 1.0; cmd uimode night no; settings put global always_finish_activities 0; settings put system user_rotation 0; settings put system accelerometer_rotation 0")
TESTS={}
def test(group):
    def w(f): TESTS.setdefault(group,[]).append(f); return f
    return w
def run(group,only=None):
    global part,API
    API=int(sh("getprop ro.build.version.sdk").strip() or 0); say("api",API,sh("getprop ro.product.model").strip(),size())
    for f in TESTS[group]:
        if only and f.__name__ not in only: continue
        part=f.__name__; say(f"== {part}"); t=time.time()
        try: f()
        except LookupError: pass
        except Exception: say("  ERROR",traceback.format_exc()[-1500:]); shot("ERROR")
        crashes(); reset(); say(f"   {time.time()-t:.0f}s")
