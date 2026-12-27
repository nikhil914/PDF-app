from phone import *
import sys
G="Travel guide.pdf"; L="Long report.pdf"
def mem(): m=re.search(r"TOTAL PSS:\s+(\d+)",sh(f"dumpsys meminfo {PKG}")); return int(m[1])//1024 if m else 0
def two():
    fresh(); view(L); view(G); see("1 of 12",12); say("  memory with one shown",mem(),"MB")
    tap("Side by side view"); shot("choices"); tap(L); time.sleep(3)
@test("side")
def two_documents():
    two(); see("Swap sides"); see(f"Close the side of {L}"); shot("two"); say("  ",texts()[:500]); say("  memory with two shown",mem(),"MB")
    press(.5,.7); time.sleep(1); shot("below"); say("  ",texts()[:200])
    swipe(.5,.75,.5,.6); swipe(.5,.75,.5,.6); shot("scrolled-below"); press(.5,.3); shot("above")
    if not find("Scroll both together"): ok("link button",False)
    tap("Scroll both together"); swipe(.5,.4,.5,.2); time.sleep(1); shot("together")
    tap("Swap sides"); time.sleep(1); shot("swapped"); say("  ",texts()[:300])
    n=has("Divider"); x,y=n.mid(); say("  divider",n.b); sh(f"input swipe {x} {y} {x} {y-400} 500"); time.sleep(1.5); shot("divider-up")
    back(); gone("Swap sides",name="Back leaves the view"); ok("still in a document",bool(find("Contents"))); shot("after-back"); back(); see("Continue reading"); 
@test("side")
def tools():
    two(); tap("Mark up"); tap("Pen"); x,y=at(.35,.66); W,H=size()
    draw([(x+i*12,y+(i%4)*14) for i in range(24)]); time.sleep(1); shot("pen-below"); say("  ",texts()[:400]); see("Undo: Draw")
    tap("Done"); tap("Find"); typ("the"); time.sleep(3); shot("find-below"); say("  ",texts()[:200]); back(); back(); time.sleep(1); shot("after"); see("Swap sides",name="search closed first")
@test("side")
def same_document():
    fresh(); view(L); time.sleep(2); tap("More",exact=True); tap("Side by side view"); tap("This document, another place"); time.sleep(2); shot("same")
    press(.5,.7); tap("Contents"); time.sleep(1); shot("contents"); tap("Pages",3,must=False); time.sleep(1); shot("contents-pages"); back(); time.sleep(1); shot("same-end"); say("  memory",mem(),"MB")
@test("side")
def turned():
    two(); rotate(1); shot("landscape"); say("  ",texts()[:500]); press(.75,.7); shot("landscape-right"); rotate(0); shot("upright"); see("Swap sides")
@test("side")
def tablet():
    sh("wm size 1600x2560; wm density 320"); time.sleep(3); two(); shot("tablet"); say("  ",texts()[:500]); tap("Contents"); shot("tablet-contents"); back(); press(.75,.6); shot("tablet-right")
    sh("wm size 2560x1600"); time.sleep(3); shot("tablet-wide"); n=has("Divider"); 
    if n: x,y=n.mid(); sh(f"input swipe {x} {y} {x-400} {y} 500"); time.sleep(1.5); shot("tablet-divider")
    sh(f"dumpsys gfxinfo {PKG} reset"); tap("Scroll both together")
    for _ in range(6): swipe(.7,.8,.7,.3,250)
    g=sh(f"dumpsys gfxinfo {PKG}"); say("  frames:",re.findall(r"(Total frames rendered: \d+|Janky frames: [^\n]*|\d+th percentile: \d+ms)",g)[:6]); shot("tablet-scrolled"); say("  memory",mem(),"MB")
run(sys.argv[1],(sys.argv[2].split(",") if len(sys.argv)>2 and sys.argv[2] else None))
