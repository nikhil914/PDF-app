from phone import *
import phone
G="Travel guide.pdf"
def guide(): view(G); see("1 of 12",10)
def menu(q): tap("More",exact=True); tap(q)
def scribble(cx,cy,w,h,n=26):
    import math
    x0,y0=at(cx,cy); W,H=size()
    return [(int(x0+W*w*(i/n-.5)),int(y0+H*h*.5*math.sin(i*.9))) for i in range(n+1)]

@test("start")
def first_start():
    sh(f"pm clear {PKG}"); start(); see("Pick up where you stopped",25); shot("intro1")
    tap("Next"); shot("intro2"); back(); shot("intro-after-back"); say("  in app after Back on step 2:",inapp(),texts()[:200])
    if not inapp(): start(); say("  reopened:",texts()[:200])
    for _ in range(2): tap("Next",3,must=False)
    shot("intro3"); tap("Try the sample"); time.sleep(3); shot("sample"); see("1 of")
    back(); see("Continue reading"); shot("home"); ok("still in the app",inapp())
    back(); ok("Back on Home leaves the app",not inapp()); shot("left")
    start(); see("Continue reading"); shot("home-again")
@test("start")
def settings():
    fresh(); shot("empty-home"); tap("Settings"); see("Colours of the app"); shot("settings")
    tap("Dark"); shot("dark"); swipe(.5,.8,.5,.2); shot("dark-lower"); swipe(.5,.8,.5,.2); shot("dark-end")
    tap("Open source licences",3,must=False); shot("licences"); back(); shot("licences-back"); say("  now:",texts()[:200])
    if find("Colours of the app") or find("Privacy"): back()
    see("Your PDFs will wait here",name="settings closed to Home"); ok("in app",inapp()); shot("home-dark")
    tap("Settings"); swipe(.5,.7,.5,.4); tap("Your name",4,must=False); time.sleep(1); say("  keyboard:",kb()); shot("name-keyboard"); typ("Sam"); back(); ok("Back closes the keyboard first",not kb() and has("Your name",2)); back(); see("Your PDFs will wait here")
@test("start")
def home_list():
    fresh()
    for f in (G,"Rental form.pdf","Long report.pdf"): view(f)
    shot("three-tabs"); back(); see("Recent files"); shot("home-three")
    tap("Search by name"); typ("rent"); time.sleep(1); shot("home-search"); back(); ok("Back closes the keyboard first",not kb() and inapp())
    shot("search-no-keyboard"); back(); say("  Back with a filled search: in app",inapp()); 
    if not inapp(): start()
    shot("after-search-back"); tap("Clear the search",3,must=False)
    n=has("More for Rental form"); swipe(.5,.7,.5,.4) if n is None else None
    tap("More for"); shot("file-menu"); back(); gone("Remove from this list",name="Back closes the file menu"); ok("in app",inapp())
    tap("Sort files"); shot("sort"); back(); ok("Back closes the sort menu",inapp() and not find("Last opened"))
    tap("Show as a list"); shot("as-list"); tap("Favourites"); shot("favourites-empty"); back(); say("  Back with the favourites filter: in app",inapp())
@test("start")
def gesture_back():
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.gestural"); time.sleep(3)
    fresh(); guide(); shot("guide-gesture"); tap("Contents"); see("Chapter 1"); back("gesture"); gone("Bookmark page",name="gesture closes contents"); see("1 of 12")
    tap("Mark up"); see("Done"); back("gesture"); see("Contents",name="gesture closes mark-up"); back("gesture"); see("Continue reading",name="gesture goes Home"); back("gesture"); ok("gesture leaves the app",not inapp()); shot("left")
    sh("cmd overlay enable-exclusive --category com.android.internal.systemui.navbar.threebutton"); time.sleep(2)

@test("files")
def picker():
    fresh(); tap("Open PDF"); time.sleep(2); shot("picker"); back(); time.sleep(1)
    if not inapp(): back()
    see("Your PDFs will wait here",name="Back from the picker returns Home"); tap("Open PDF"); time.sleep(2); pick(G); see("1 of 12",12); shot("opened")
@test("files")
def from_other_app():
    fresh(); sh("input keyevent KEYCODE_HOME"); sh(f"am force-stop {PKG}"); guide(); shot("cold-view"); back(); say("  after one Back:",inapp(),texts()[:120]); shot("cold-view-back"); back(); ok("leaves",not inapp())
    r=sh("cmd package resolve-activity --brief -a android.intent.action.VIEW -t application/pdf -d content://x/y"); say("  VIEW handler:",r.strip()[-150:])
    sh("am start -a android.intent.action.VIEW -t vnd.android.document/root -d content://com.android.providers.downloads.documents/root/downloads"); time.sleep(3); shot("files-app"); keep_dismissed()
    if tap("Rental form",5,must=False):
        time.sleep(3); shot("files-app-open"); say("  opened by:",top()); tap("PDF App",2,must=False); tap("Just once",2,must=False); time.sleep(2); shot("form"); say("  screen:",texts()[:300])
    u=uri("Travel guide.pdf"); sh(f"am start -W -a android.intent.action.SEND -t application/pdf --eu android.intent.extra.STREAM {u} --grant-read-uri-permission -n {ACT}"); time.sleep(3); shot("send"); say("  after SEND:",texts()[:200])
@test("files")
def locked():
    fresh(); view("Locked statement.pdf"); see("Password needed"); shot("password"); say("  keyboard:",kb()); typ("nope"); tap("Open",exact=True); see("did not work"); shot("wrong")
    back(); say("  after Back (keyboard?):",kb(),bool(find("Password needed")))
    if find("Password needed"): back()
    gone("Password needed"); ok("in app",inapp()); shot("cancelled"); view("Locked statement.pdf"); typ("open123"); sh("input keyevent 66"); see("1 of 3",12); shot("unlocked"); back(); shot("home-locked")
@test("files")
def broken():
    fresh(); view("Broken file.pdf"); shot("broken"); say("  ",texts()[:300]); back(); ok("Back closes the message",inapp() and not find("damaged"))
@test("files")
def share_print():
    fresh(); guide(); menu("Share"); time.sleep(3); shot("share"); say("  ",top()); back(); time.sleep(1); see("1 of 12",name="back from share")
    menu("Print"); time.sleep(5); shot("print"); say("  ",top()); back(); time.sleep(1); see("1 of 12",name="back from print")
@test("saving")
def save():
    fresh(); guide(); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); shot("drawn"); tap("Done"); see("Not saved"); shot("not-saved")
    menu("Save as"); time.sleep(3); keep_dismissed(); shot("save-as"); say("  ",texts()[:300]); tap("Save",exact=False); time.sleep(3); shot("saved-as"); say("  ",texts()[:200]); gone("Not saved")
    tap("Mark up"); tap("Pen"); draw(scribble(.5,.6,.4,.06)); tap("Done"); see("Not saved"); menu("Save"); time.sleep(2); shot("saved"); gone("Not saved",name="saves in place")
    say("  files:",sh("ls -la /sdcard/Download").replace("\n","; ")); back(); shot("home-after-save"); sh(f"am force-stop {PKG}"); start(); see("Continue reading"); shot("home-restart"); tap("Continue reading"); time.sleep(3); shot("reopened"); say("  ",texts()[:200])
@test("saving")
def save_shared():
    fresh(); guide(); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); tap("Done"); menu("Save"); time.sleep(2); shot("save-readonly"); say("  ",texts()[:300]); back(); time.sleep(1); shot("after"); say("  ",texts()[:200])
    back(); shot("home-unsaved"); back(); ok("leaves",not inapp()); sh(f"am force-stop {PKG}"); time.sleep(1); start(); time.sleep(3); shot("draft-question"); say("  ",texts()[:300])
    if find("Restore",exact=True): tap("Restore",exact=True); time.sleep(3); shot("restored"); say("  ",texts()[:200])
@test("saving")
def lent_file():
    fresh(); guide(); back(); back(); sh(f"am force-stop {PKG}"); time.sleep(1); start(); tap("Continue reading"); see("1 of 12",10,name="a lent file opens after a restart"); shot("lent"); back(); tap("More for Travel guide"); tap("Remove from this list"); time.sleep(1); shot("removed"); time.sleep(12); say("  kept:",sh(f"run-as {PKG} ls files/received"))
@test("saving")
def close_unsaved():
    fresh(); guide(); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); tap("Done"); menu("Close"); see("Save changes"); shot("ask"); back(); gone("Save changes",name="Back keeps it open"); see("Not saved"); menu("Close"); tap("Don't save"); time.sleep(1); shot("closed"); say("  ",texts()[:200])

@test("read")
def reading():
    fresh(); guide(); shot("reader"); press(.5,.5); shot("bars-hidden"); say("  bars after a tap:",bool(find("Contents"))); press(.5,.5); see("Contents")
    swipe(.5,.75,.5,.25); shot("scrolled"); swipe(.5,.35,.5,.6); see("Contents",name="bars return on scrolling back")
    tap("Contents"); see("Chapter 2"); shot("contents"); back(); gone("Chapter 2",name="Back closes contents"); see("Contents")
    tap("Contents"); tap("Chapter 2"); time.sleep(1.5); see("4 of 12",name="the bars stay after choosing a chapter"); shot("chapter2")
    tap("Contents"); tap("Pages",exact=True); time.sleep(2); shot("page-list"); tap("Bookmarks",exact=True,must=False); shot("bookmarks"); tap("Comments",exact=True,must=False); shot("comments"); back(); see("4 of 12")
    tap("Display"); see("Page colour"); shot("display"); tap("Sepia"); shot("sepia"); tap("Two pages",must=False); back(); gone("Page colour",name="Back closes Display"); shot("two-pages"); tap("Display"); tap("Dark",exact=True); tap("One page",must=False); back(); shot("dark-one"); swipe(.8,.5,.2,.5); shot("next-page")
    tap("Display"); tap("Scroll",must=False); see("Page colour",name="the sheet stays when the layout changes"); tap("Zoom in"); see("Page colour",name="the sheet stays when zooming"); tap("Light",exact=True); shot("display-light"); back()
@test("read")
def searching():
    fresh(); guide(); tap("Find"); time.sleep(1); shot("find"); say("  keyboard:",kb()); typ("river"); sh("input keyevent 66"); time.sleep(3); shot("found"); say("  ",texts()[:300])
    tap("Next result"); time.sleep(1); shot("next"); tap("Show all results"); time.sleep(1); shot("results"); back(); say("  Back 1:",kb(),texts()[:160]); shot("results-back1"); back(); say("  Back 2:",kb(),texts()[:160]); shot("results-back2")
    if find("Next result"): back(); shot("results-back3")
    ok("reader is back",inapp() and has("Contents",3))
    tap("Find"); typ("zzz"); sh("input keyevent 66"); time.sleep(2); shot("none"); tap("Search options",must=False); shot("options"); back(); say("  ",texts()[:160]); back(); say("  ",texts()[:160])
@test("read")
def selecting():
    fresh(); guide(); x,y=at(.4,.42); sh(f"input swipe {x} {y} {x} {y} 900"); time.sleep(1.2); shot("selected"); see("Copy"); back(); gone("Copy",name="Back clears the selection"); see("1 of 12")
    sh(f"input swipe {x} {y} {x} {y} 900"); time.sleep(1); tap("Highlight yellow",3,must=False); time.sleep(1); shot("highlighted"); sh(f"input swipe {x} {y+200} {x} {y+200} 900"); time.sleep(1); tap("Copy"); time.sleep(1); shot("copied"); sh(f"input swipe {x} {y+300} {x} {y+300} 900"); time.sleep(1); tap("Add a note",3,must=False); time.sleep(1); shot("note"); typ("check this"); shot("note-typed"); back(); shot("note-back"); say("  ",kb(),texts()[:200])
@test("read")
def extend():
    fresh(); guide(); x,y=at(.4,.42); sh("; ".join([f"input motionevent DOWN {x} {y}","sleep 1"]+[f"input motionevent MOVE {x+i*30} {y+i*12}" for i in range(1,10)]+[f"input motionevent UP {x+270} {y+108}"])); time.sleep(1); shot("dragged"); tap("Copy"); time.sleep(1); shot("copied"); sh(f"input swipe {x} {y} {x} {y} 900"); time.sleep(1); shot("one-word")
@test("read")
def menus_and_links():
    fresh(); guide(); tap("Go to day 4",2,must=False); tap("1 of 12"); see("Go to page"); shot("go-to-page"); say("  keyboard:",kb()); typ("7"); back(); back() if find("Go to page",exact=True) else None; ok("dialog closed, still reading",inapp() and has("of 12",3))
    tap("1 of 12"); typ("7"); sh("input keyevent 66"); time.sleep(1.5); see("7 of 12"); shot("page7")
    tap("More",exact=True); shot("menu"); back(); gone("Print",name="Back closes the menu"); see("7 of 12"); tap("More",exact=True); tap("Protect"); time.sleep(1); shot("protect-menu"); back(); see("7 of 12")
    tap("7 of 12"); typ("1"); sh("input keyevent 66"); time.sleep(1.5); press(.18,.205); time.sleep(1.5); shot("link-tapped"); say("  after tapping the link:",texts()[:150])
    x,y=at(.5,.5); sh(f"input tap {x} {y}; input tap {x} {y}"); time.sleep(1.5); shot("double-tap")
@test("read")
def long_report():
    fresh(); view("Long report.pdf"); see("1 of 300",15)
    for _ in range(6): sh("input swipe 500 1800 500 400 90")
    time.sleep(.3); shot("flinging"); time.sleep(2); shot("flung"); w,h=size(); sh(f"input swipe {w-15} {int(h*.2)} {w-15} {int(h*.7)} 1500"); time.sleep(1.5); shot("scrubber"); say("  ",texts()[:200])
    say("  frames:",sh(f"dumpsys gfxinfo {PKG} | grep -E 'Total frames|Janky|percentile'").replace("\n","; ")); say("  memory:",sh(f"dumpsys meminfo {PKG} | grep -E 'TOTAL PSS|Native Heap|Dalvik Heap' | head -3").replace("\n","; "))
@test("read")
def form():
    fresh(); view("Rental form.pdf"); time.sleep(1); shot("form"); say("  ",texts()[:300]); n=has("Name",2); 
    if n: x,y=n.mid(); sh(f"input tap {x} {y}")
    else: press(.5,.24)
    time.sleep(1.5); shot("field"); say("  keyboard:",kb()); typ("Sam Lee"); shot("typed"); back(); ok("Back closes the keyboard only",inapp() and not kb()); shot("filled"); say("  ",texts()[:300]); back(); shot("form-back"); say("  ",texts()[:200])

@test("mark")
def tools():
    fresh(); guide(); tap("Mark up"); see("Done"); shot("tray"); tap("Pen"); shot("pen"); draw(scribble(.5,.4,.6,.1)); shot("stroke"); back(); see("Pick a tool",name="Back puts the pen down"); back(); see("Contents",name="Back closes mark-up"); see("Not saved"); back(); see("Continue reading",name="Back goes Home"); shot("home-unsaved"); back(); ok("leaves",not inapp()); start(); shot("return"); say("  ",texts()[:200])
@test("mark")
def words():
    fresh(); guide(); tap("Mark up"); tap("Text",exact=True); press(.5,.5); time.sleep(1); shot("text"); say("  keyboard:",kb(),texts()[:250]); typ("Hello there"); shot("text-typed"); back(); say("  Back 1:",kb(),texts()[:200]); shot("text-back"); tap("Add",3,must=False); shot("text-added")
    tap("Done",must=False); tap("Mark up",3,must=False); tap("Note",exact=True); press(.3,.6); time.sleep(1); shot("note"); typ("A note"); tap("Add",3,must=False); shot("note-added"); say("  ",texts()[:250])
@test("mark")
def all_tools():
    fresh(); guide(); tap("Mark up"); tap("All tools"); time.sleep(1); shot("all-tools"); back(); gone("Whole strokes"); see("Done",name="Back closes the sheet only"); tap("All tools"); tap("Arrow"); swipe(.3,.35,.7,.45,600); shot("arrow"); tap("Style"); time.sleep(1); shot("style"); back(); see("Done")
    tap("Arrow",exact=True); time.sleep(1); tap("Stamp",exact=True); press(.5,.6); time.sleep(1); shot("stamp"); tap("Style",must=False); time.sleep(1); shot("stamp-style"); back(); say("  ",texts()[:200])
    tap("Highlight",exact=True); swipe(.2,.33,.8,.36,900); shot("highlight"); tap("Eraser"); shot("eraser"); swipe(.3,.35,.7,.45,600); shot("erased"); tap("Undo"); shot("undone"); back(); press(.5,.6); time.sleep(1); shot("selected-mark"); say("  ",texts()[:200]); back(); shot("mark-deselected"); see("Done")

@test("sign")
def drawing():
    fresh(); guide(); tap("Sign",exact=True); see("Draw your signature here"); shot("pad"); n=has("Draw your signature here"); x0,y0,x1,y1=n.b; say("  pad",n.b)
    import math; cy=(y0+y1)//2; pts=[(int(x0+(x1-x0)*(.2+.6*i/26)),int(cy+90*math.sin(i*.8))) for i in range(27)]
    draw(pts); shot("drawn"); back(); gone("Place on the page",name="Back closes the sheet"); see("1 of 12"); tap("Sign",exact=True); time.sleep(1); shot("pad-again"); draw(pts); tap("Place on the page"); time.sleep(1.5); see("Place your signature"); shot("placing"); back(); gone("Place your signature",name="Back gives up placing"); see("1 of 12")
    tap("Sign",exact=True); time.sleep(1); shot("saved-signatures"); tap("Place on the page",4); time.sleep(1.5); shot("placing2"); swipe(.5,.5,.6,.65,700); shot("dragged"); tap("Place",exact=True); time.sleep(1.5); shot("placed"); see("Signature added"); time.sleep(6); see("Not saved"); shot("signed")
@test("sign")
def typing():
    fresh(); guide(); tap("Sign",exact=True); tap("Type",exact=True); shot("type"); tap("Your name",must=False); typ("Sam Lee"); time.sleep(1); shot("typed"); say("  keyboard:",kb(),texts()[:300]); back(); say("  Back 1:",kb(),bool(find("Place on the page"))); shot("typed-back"); tap("Place on the page",4,must=False); time.sleep(1.5); shot("typed-placing"); tap("Place",exact=True); time.sleep(1); shot("typed-placed")
    tap("Sign",exact=True); tap("New signature",3,must=False); tap("Picture",exact=True); shot("picture"); tap("Choose a picture"); time.sleep(2); shot("picture-picker"); back(); time.sleep(1); shot("picture-back"); say("  ",texts()[:200])
@test("sign")
def home_sign():
    fresh(); tap("Sign",exact=True); time.sleep(2); pick(G); time.sleep(4); shot("home-sign"); see("Draw your signature here"); back(); see("1 of 12"); back(); see("Continue reading")
@test("sign")
def redact():
    fresh(); guide(); tap("More",exact=True); tap("Protect"); tap("Redact"); time.sleep(1); shot("redact"); swipe(.2,.35,.7,.4,700); time.sleep(1); shot("marked"); back(); see("Stop redacting"); shot("stop"); back(); gone("Stop redacting"); back(); tap("Stop",exact=True); see("Contents"); shot("stopped")
    tap("More",exact=True); tap("Protect"); tap("Redact"); swipe(.2,.35,.7,.4,700); time.sleep(1); say("  ",texts()[:300]); n=[m for m in tree() if m.t.startswith("Redact")]; 
    if n: x,y=n[-1].mid(); sh(f"input tap {x} {y}"); time.sleep(1); shot("redact-ask"); tap("Redact for good",3,must=False); time.sleep(4); shot("redacted"); say("  ",texts()[:200])

@test("pages")
def organize():
    fresh(); guide(); tap("Pages",exact=True); time.sleep(2); see("12 pages"); shot("grid"); press(.3,.3); time.sleep(.7); shot("selected"); say("  ",texts()[:250]); back(); gone("page selected",name="Back clears the selection"); press(.3,.3); tap("Rotate right"); shot("rotated"); back(); back(); see("Discard page changes"); shot("discard"); back(); gone("Discard page changes"); see("12 pages"); tap("Done"); time.sleep(3); shot("applied"); see("Not saved")
    tap("Pages",exact=True); time.sleep(2); tap("Insert"); shot("insert"); back(); see("12 pages",name="Back closes the menu only"); tap("Add to pages"); tap("Watermark"); time.sleep(1); shot("watermark"); back(); say("  ",kb(),texts()[:120]); see("12 pages"); tap("Split"); time.sleep(1); shot("split"); back(); see("12 pages"); back(); see("Contents",name="Back leaves the organizer when nothing changed")
@test("pages")
def drag_page():
    fresh(); guide(); tap("Pages",exact=True); time.sleep(2); x,y=at(.25,.3); u,v=at(.75,.3); sh(f"input draganddrop {x} {y} {u} {v} 1500"); time.sleep(1.5); shot("moved"); say("  ",texts()[:300]); press(.3,.3); 
    n=has("More",2,exact=True); 
    if n: tap("More",exact=True); shot("more"); tap("Crop"); time.sleep(1.5); shot("crop"); back(); shot("crop-back")
@test("pages")
def combine():
    fresh(); tap("Combine files"); time.sleep(2); shot("combine-picker"); back(); time.sleep(1); see("Your PDFs will wait here",name="nothing chosen goes Home"); tap("Combine files"); time.sleep(2); pick("Travel guide.pdf","Rental form.pdf"); time.sleep(4); shot("combined"); see("13 pages"); back(); gone("pages selected",name="Back clears the selection first"); back(); see("Discard the new document"); shot("combine-back"); back(); tap("Save",exact=True); time.sleep(3); shot("combine-save"); tap("Save",must=False); time.sleep(3); shot("combine-saved"); say("  ",texts()[:300])
@test("pages")
def pictures():
    fresh(); tap("Pictures to PDF"); time.sleep(2); shot("pictures-picker"); pick("Photo 1.jpg"); time.sleep(4); shot("pictures"); say("  ",texts()[:200])
@test("pages")
def shrink_protect():
    fresh(); guide(); back(); tap("Make smaller"); time.sleep(2); say("  dialog:",[ (n.t,n.b) for n in tree() if n.t.endswith("pdf")]); pick(G); time.sleep(5); shot("shrink"); say("  ",texts()[:250]); back(); time.sleep(1); shot("shrink-back"); say("  ",texts()[:200]); back(); say("  ",texts()[:200])
    fresh(); tap("Add a password"); time.sleep(2); pick(G); time.sleep(4); shot("protect"); say("  ",texts()[:300]); see("Protect with a password"); typ("abc"); shot("protect-typed"); back(); say("  ",kb(),texts()[:160]); 
    if find("Protect with a password"): back()
    see("1 of 12")
@test("pages")
def ask_ai():
    fresh(); guide(); menu("Ask AI"); time.sleep(1); shot("ask"); tap("Set up"); time.sleep(1); shot("setup"); say("  ",texts()[:300]); back(); shot("setup-back"); see("Ask AI",name="Back closes the settings only"); back(); see("Contents",name="Back closes Ask AI")

@test("device")
def rotation():
    fresh(False); tap("Next",20); rotate(1); shot("intro-land"); say("  ",texts()[:150]); rotate(0); shot("intro-port"); say("  ",texts()[:150]); tap("Skip"); guide(); tap("Contents"); tap("Chapter 2"); time.sleep(1); rotate(1); shot("reader-land"); see("4 of 12"); rotate(0); shot("reader-port"); see("4 of 12")
    tap("Sign",exact=True); n=has("Draw your signature here"); x0,y0,x1,y1=n.b; cy=(y0+y1)//2; draw([(int(x0+(x1-x0)*(.2+.6*i/20)),cy+(60 if i%2 else -60)) for i in range(21)]); shot("sign-port"); rotate(1); time.sleep(1); shot("sign-land"); say("  ",texts()[:250]); rotate(0); shot("sign-port2"); tap("Place on the page",must=False); time.sleep(1.5); shot("sign-place"); gone("Draw your signature here",name="the drawing survives a turn"); say("  ",texts()[:200])
@test("device")
def rotation2():
    fresh(); guide(); rotate(1); shot("bars-land"); see("Mark up",name="bars after turning"); swipe(.5,.6,.5,.4); rotate(0); tap("Find",2,must=False) or press(.5,.5); tap("Find",3,must=False); typ("river"); sh("input keyevent 66"); time.sleep(2); rotate(1); shot("find-land"); say("  ",texts()[:200]); rotate(0); shot("find-port"); back(); back() if find("Next result") else None
    tap("Mark up"); tap("Text",exact=True); press(.5,.5); typ("Half written"); rotate(1); shot("text-land"); ok("typed words survive a turn",has("Half written",3)); rotate(0); shot("text-port")
    fresh(); guide(); tap("Pages",exact=True); time.sleep(2); press(.3,.3); tap("Rotate right"); rotate(1); shot("pages-land"); see("page selected"); rotate(0); shot("pages-port"); back(); back(); see("Discard page changes"); rotate(1); shot("discard-land"); rotate(0)
@test("device")
def small():
    sh("wm size 720x1280; wm density 320"); time.sleep(2); fresh(False); see("Next",20); shot("intro"); tap("Skip"); shot("home"); guide(); shot("reader"); tap("Mark up"); shot("tray"); tap("Done"); tap("Sign",exact=True); time.sleep(1); shot("sign"); back(); tap("Pages",exact=True); time.sleep(2); shot("pages"); press(.3,.3); shot("pages-selected"); back(); back(); tap("Display"); time.sleep(1); shot("display"); back(); back(); shot("home2"); tap("Settings"); shot("settings")
@test("looks")
def tablet():
    sh("wm size 1600x2560; wm density 320"); time.sleep(3); fresh(False); see("Next",20); shot("intro"); tap("Skip"); shot("home"); guide(); shot("reader"); tap("Contents"); shot("contents"); back(); see("Mark up"); tap("Mark up"); shot("tray"); back(); tap("Sign",exact=True); time.sleep(1); shot("sign"); back(); rotate(1); time.sleep(1); shot("land"); tap("Contents"); tap("Ask AI",must=False); time.sleep(1); shot("land-panels"); back(); shot("land-back1"); back(); shot("land-back2"); say("  ",texts()[:200]); tap("Pages",exact=True,must=False); time.sleep(2); shot("land-pages"); back(); back(); shot("land-home"); rotate(0)
@test("looks")
def large_text():
    sh("settings put system font_scale 2.0"); time.sleep(2); fresh(False); see("Next",20); shot("intro"); tap("Skip"); shot("home"); guide(); shot("reader"); tap("Mark up"); shot("tray"); tap("Done",must=False); tap("Sign",exact=True); time.sleep(1); shot("sign"); back(); tap("Pages",exact=True); time.sleep(2); shot("pages"); press(.3,.3); shot("pages-selected"); back(); back(); tap("Display"); time.sleep(1); shot("display"); back(); tap("More",exact=True); shot("menu"); back(); back(); shot("home2"); tap("Settings"); shot("settings")
@test("looks")
def night():
    sh("cmd uimode night yes"); time.sleep(1); fresh(False); see("Next",20); shot("intro"); tap("Skip"); shot("home"); guide(); shot("reader"); tap("Mark up"); shot("tray"); tap("Done"); tap("Sign",exact=True); time.sleep(1); shot("sign"); back(); tap("Pages",exact=True); time.sleep(2); shot("pages"); back(); tap("More",exact=True); shot("menu"); back(); sh("cmd uimode night no"); time.sleep(2); shot("day-again"); see("1 of 12"); back()
@test("stops")
def stopped():
    fresh(); guide(); view("Rental form.pdf"); view(G); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); back(); back(); tap("Contents"); tap("Chapter 2"); time.sleep(2); shot("before"); sh("input keyevent KEYCODE_HOME"); time.sleep(3); sh(f"am kill {PKG}"); time.sleep(1); say("  pid after kill:",repr(sh(f"pidof {PKG}").strip())); start(); time.sleep(4); shot("after"); say("  ",texts()[:300]); 
    if find("Restore",exact=True): tap("Restore",exact=True); time.sleep(3); shot("restored"); say("  ",texts()[:300])
    ok("the same document is in front",has("4 of 12",3))
@test("stops")
def dont_keep():
    sh("settings put global always_finish_activities 1"); fresh(); tap("Open PDF"); time.sleep(3); pick(G); see("1 of 12",12); shot("picked"); tap("Sign",exact=True); time.sleep(1); tap("Picture",exact=True); tap("Choose a picture"); time.sleep(2); pick("Photo 1.jpg"); time.sleep(3); shot("picture-back"); say("  ",texts()[:250])
@test("stops")
def killed_picking():
    fresh(); guide(); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); tap("Done"); menu("Save as"); time.sleep(3); sh(f"am kill {PKG}"); time.sleep(1); say("  pid:",repr(sh(f"pidof {PKG}").strip())); tap("Save"); time.sleep(5); shot("after"); say("  ",texts()[:400])
def paper():
    time.sleep(3); shot("editor"); say("  ",texts()[:400])
@test("scan")
def scan_photos():
    fresh(); shot("home"); tap("Scan to PDF"); time.sleep(3); shot("start"); say("  ",top(),texts()[:300])
    if find("Something went wrong"): tap("Cancel"); time.sleep(2); shot("after-cancel"); say("  ",top(),texts()[:300])
    elif not inapp(): back(); time.sleep(2); shot("after-back"); say("  ",top(),texts()[:300])
    if not find("Choose photos") and find("Scan to PDF"): tap("Scan to PDF"); time.sleep(3)
    tap("Choose photos",4,must=False) or tap("Add photos"); time.sleep(3); shot("photo-picker"); pick("Letter 1.jpg","Letter 2.jpg"); time.sleep(6); shot("pages"); say("  ",texts()[:300]); tap("Page 1",exact=True); paper()
    for f in ("Black & white","Grey","Faint text","Photo","Original","Auto"): 
        if tap(f,2,exact=True,must=False): time.sleep(1.5); shot("filter-"+f.replace(" & "," ").replace(" ","-"))
    tap("Adjust",2,must=False); shot("adjust"); back(); shot("adjust-back"); tap("Corners",2,must=False); time.sleep(1); shot("corners"); rotate(1); shot("corners-land"); rotate(0); back(); shot("corners-back"); say("  ",texts()[:200])
    if not find("Save PDF"): back()
    see("Save PDF",name="Back returns to the pages"); back(); see("Throw this scan away?"); shot("discard"); back(); gone("Throw this scan away?")
    sh("input keyevent KEYCODE_HOME"); time.sleep(2); sh(f"am kill {PKG}"); time.sleep(1); start(); time.sleep(3); shot("after-kill"); say("  ",texts()[:300])
    if not find("Save PDF"): tap("Scan to PDF",3,must=False); time.sleep(2); shot("scan-again")
    tap("Save PDF"); time.sleep(3); shot("save-as"); tap("Save",3,must=False); time.sleep(5); shot("saved"); say("  ",texts()[:200])
@test("scan")
def scan_camera():
    fresh(); tap("Scan to PDF"); time.sleep(4); shot("start"); say("  ",top(),texts()[:300])
    if find("Something went wrong"): tap("Cancel"); time.sleep(2); say("  after Cancel",texts()[:200])
    if inapp() and find("Use the camera"): tap("Use the camera"); time.sleep(4); shot("camera"); say("  ",top(),texts()[:300])
    for q in ("While using the app","NEXT","Next","Allow","Got it","OK"):
        if find(q,exact=True): tap(q,1,must=False); time.sleep(1.5)
    shot("camera2"); say("  ",top(),texts()[:300]); tap("Shutter",3,must=False) or sh("input keyevent 27"); time.sleep(4); shot("taken"); say("  ",texts()[:300]); tap("Done",3,must=False); time.sleep(4); shot("back-in-app"); say("  ",top(),texts()[:300]); back(); time.sleep(1); shot("back"); say("  ",inapp(),texts()[:200])
@test("smoke")
def smoke():
    fresh(False); see("Next",40); shot("intro"); tap("Skip"); shot("home"); tap("Try the sample"); time.sleep(3); see("1 of"); shot("sample"); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); shot("pen"); back(); back(); tap("Sign",exact=True); time.sleep(1); shot("sign"); back(); tap("Pages",exact=True); time.sleep(2); shot("pages"); back(); tap("Contents"); time.sleep(1); shot("contents"); back(); menu("Save as"); time.sleep(3); shot("save-as"); tap("Save",must=False); time.sleep(3); shot("saved"); say("  ",texts()[:250]); back(); see("Continue reading"); shot("home2"); tap("Settings"); shot("settings"); back(); tap("Open PDF"); time.sleep(3); shot("picker"); back(); time.sleep(1); back() if not inapp() else None; menu("Ask AI") if find("More",exact=True) else None; back(); back(); say("  in app:",inapp())
def aloud():
    o=sh("dumpsys media_session"); i=o.find("read-aloud"); m=re.search(r"state=PlaybackState \{state=(\w+)",o[i:i+2500] if i>=0 else ""); return m[1] if m else None
def until(name,f,t=20):
    e=time.time()+t
    while time.time()<e:
        if f(): return ok(name,True)
        time.sleep(.8)
    return ok(name,False)
def scanned():
    """Two photographed letters as an open PDF."""
    tap("Scan to PDF"); time.sleep(3)
    if find("Something went wrong"): tap("Cancel"); time.sleep(2)
    elif not inapp(): back(); time.sleep(2)
    if not find("Choose photos") and find("Scan to PDF"): tap("Scan to PDF"); time.sleep(3)
    tap("Choose photos",4,must=False) or tap("Add photos"); time.sleep(2); pick("Letter 1.jpg","Letter 2.jpg"); see("2 pages",20); tap("Save PDF"); time.sleep(3); tap("Save",5); see("1 of 2",20)
def recognised():
    menu("Recognize text in scans"); time.sleep(.5); shot("recognising"); say("  ",texts()[:200]); t=time.time()
    until("text recognised",lambda: find("OK",exact=True),150); say(f"  after {time.time()-t:.0f}s",texts()[:300]); shot("recognised"); tap("OK",exact=True)
@test("together")
def paper_to_voice():
    fresh(); scanned(); shot("scanned"); recognised()
    tap("Find"); typ("bridges"); sh("input keyevent 66"); time.sleep(3); shot("found"); say("  ",texts()[:200]); ok("finds a word of the paper",bool(re.search(r"\d+ of \d+",texts()))); back(); back() if find("Next result") else None
    see("Contents"); menu("Read aloud"); until("reads the paper aloud",lambda: aloud() in ("PLAYING","3")); time.sleep(3); shot("reading"); say("  ",texts()[:300])
    menu("Side by side view"); shot("choices"); tap("This document, another place"); time.sleep(2); shot("both"); see("Swap sides"); ok("still reading aloud",aloud() in ("PLAYING","3")); say("  ",texts()[:400])
    tap("Sign",exact=True,wait=4); time.sleep(1); n=has("Draw your signature here"); x0,y0,x1,y1=n.b; cy=(y0+y1)//2; draw([(int(x0+(x1-x0)*(.2+.6*i/20)),cy+(60 if i%2 else -60)) for i in range(21)]); tap("Place on the page"); time.sleep(1.5); shot("placing"); tap("Place",exact=True); time.sleep(3); shot("signed"); say("  ",texts()[:300])
    menu("Save"); time.sleep(3); shot("saved"); gone("Not saved",name="saved in place"); gone("changed on disk")
    back(); gone("Swap sides",name="Back leaves side by side"); ok("still in the document",inapp() and has("1 of 2",3)); shot("one-again")
    back(); see("Continue reading",name="Back goes Home"); shot("home"); say("  aloud at home:",aloud(),texts()[:300]); tap("Stop reading",3,must=False); time.sleep(1)
    back(); ok("Back on Home leaves",not inapp()); sh(f"am force-stop {PKG}"); start(); tap("Continue reading"); see("of 2",15); shot("reopened"); tap("Find"); typ("bridges"); sh("input keyevent 66"); time.sleep(3); ok("text is still there",bool(re.search(r"\d+ of \d+",texts()))); shot("found-again")
@test("together")
def back_levels():
    fresh(); guide(); menu("Side by side view"); tap("This document, another place"); time.sleep(2); see("Swap sides")
    tap("Mark up"); tap("Pen"); back(); see("Pick a tool",name="Back puts the pen down"); back(); see("Contents",name="Back closes mark-up"); see("Swap sides",name="both sides still there")
    tap("Contents"); time.sleep(1); back(); see("Swap sides",name="Back closes the contents first"); tap("Display"); back(); see("Swap sides",name="Back closes Display first")
    menu("Read aloud"); time.sleep(3); tap("Voice and speed",4); time.sleep(1); shot("voices"); back(); see("Swap sides",name="Back closes the voices first"); shot("reading-both")
    rotate(1); shot("turned"); say("  ",texts()[:400]); see("Swap sides",name="both sides after turning"); back(); shot("turned-one"); gone("Swap sides",name="Back leaves side by side, turned"); see("Mark up",name="bars after leaving"); rotate(0); shot("upright"); back(); see("Continue reading"); shot("home-reading"); back(); ok("leaves",not inapp())
@test("together")
def save_as():
    fresh(); guide(); tap("Mark up"); tap("Pen"); draw(scribble(.5,.45,.5,.1)); tap("Done"); menu("Save as"); time.sleep(3); tap("Save",exact=False); time.sleep(3); shot("saved-as"); see("Travel guide (1).pdf",name="the new name shows at once")
    tap("Mark up"); tap("Pen"); draw(scribble(.5,.6,.4,.06)); tap("Done"); menu("Save"); time.sleep(3); shot("saved"); gone("changed on disk",name="no question about the disk"); gone("Not saved",name="saves in place")
    sh('cp "/sdcard/Download/Rental form.pdf" "/sdcard/Download/Travel guide (1).pdf"'); time.sleep(1); tap("Mark up"); tap("Pen"); draw(scribble(.5,.3,.4,.06)); tap("Done"); menu("Save"); time.sleep(3); shot("other-app"); see("has changed on disk",name="asks when another app changed it"); back(); see("Not saved",name="Back keeps the changes")
@test("together")
def media_list():
    fresh(); guide(); shot("media-list"); ok("a PDF of the media list opens",inapp())
@test("together")
def recognise_and_leave():
    fresh(); scanned(); menu("Recognize text in scans"); time.sleep(1); back(); shot("home-while"); see("Continue reading"); rotate(1); time.sleep(3); rotate(0); shot("home-after-turn"); time.sleep(20); tap("Continue reading"); time.sleep(2); shot("back-in"); say("  ",texts()[:300]); until("finished in the background",lambda: find("OK",exact=True),120); shot("finished")
@test("together")
def size_and_memory():
    p=sh(f"pm path {PKG} | head -1 | cut -d: -f2").strip(); adb("pull",p,"/tmp/app.apk",t=120); import zipfile,collections; c=collections.Counter()
    for i in zipfile.ZipFile("/tmp/app.apk").infolist(): c["/".join(i.filename.split("/")[:2]) if i.filename.startswith("lib/") else i.filename.split("/")[0].split(".")[-1]]+=i.compress_size
    say("  MB:",{k:round(v/1048576,1) for k,v in c.most_common(9)},"all",round(os.path.getsize("/tmp/app.apk")/1048576,1))
    say(sh(f"dumpsys package {PKG} | grep -E 'codePath|versionName|primaryCpuAbi'")); say(sh(f"du -sh $(dirname $(pm path {PKG} | head -1 | cut -d: -f2))")); fresh(); guide(); m=re.search(r"TOTAL PSS:\s+(\d+)",sh(f"dumpsys meminfo {PKG}")); say("  memory with a document",m and int(m[1])//1024,"MB")
@test("release")
def certificate():
    fresh(); guide(); tap("Sign",exact=True); swipe(.5,.8,.5,.4); tap("Sign with a certificate"); time.sleep(1.5); shot("cert"); say("  ",texts()[:500]); tap("Choose a file"); time.sleep(2); shot("cert-picker"); pick("Sam.p12"); time.sleep(2); shot("cert-chosen"); say("  ",texts()[:500])
    tap("Password of the file"); typ("test123"); time.sleep(3); shot("cert-typed"); say("  ",texts()[:700]); 
    if kb(): back()
    say("  ",texts()[:700]); n=[m for m in tree() if m.t in("Sign","Sign and save","Sign document","Next","Open","Continue") and m.on]
    if n: x,y=n[-1].mid(); sh(f"input tap {x} {y}"); time.sleep(4); shot("cert-next"); say("  ",texts()[:700])
    n=[m for m in tree() if m.t in("Sign","Sign and save","Sign document","Save") and m.on]
    if n: x,y=n[-1].mid(); sh(f"input tap {x} {y}"); time.sleep(4); shot("cert-next2"); say("  ",texts()[:700])
@test("release")
def password():
    fresh(); guide(); tap("More",exact=True); tap("Protect"); time.sleep(.7); shot("menu"); tap("password"); time.sleep(1); tap("Password to open"); typ("abc123"); tap("The same password again"); typ("abc123"); 
    if kb(): back()
    shot("protect"); say("  ",texts()[:400]); n=[m for m in tree() if m.t in("Protect","Save","OK","Set password") and m.on]
    if n: x,y=n[-1].mid(); sh(f"input tap {x} {y}"); time.sleep(4); shot("protected"); say("  ",texts()[:400])
    menu("Save as"); time.sleep(3); tap("Save"); time.sleep(4); shot("saved"); say("  ",texts()[:300]); sh(f"am force-stop {PKG}"); start(); tap("Continue reading"); time.sleep(3); see("Password needed"); typ("abc123"); sh("input keyevent 66"); see("1 of 12",12); shot("opened-again")
@test("release")
def ai_key():
    fresh(); guide(); menu("Ask AI"); time.sleep(1); tap("Set up"); time.sleep(1); tap("OpenAI",3,must=False); tap("Your key"); typ("not-a-real-key"); tap("Model",exact=True); typ("some-model")
    if kb(): back()
    shot("key"); say("  ",texts()[:500]); swipe(.5,.7,.5,.3); tap("Save",exact=True,must=False); time.sleep(2); shot("key-saved"); say("  ",texts()[:500]); sh(f"am force-stop {PKG}"); start(); tap("Continue reading"); see("1 of 12",10); menu("Ask AI"); time.sleep(1.5); shot("ask-again"); say("  ",texts()[:500]); tap("AI settings",3,must=False); time.sleep(1); shot("settings-again"); say("  ",texts()[:500])
@test("release")
def print_and_text():
    fresh(); guide(); menu("Print"); time.sleep(8); shot("print"); say("  ",top(),texts()[:300]); back(); time.sleep(1); tap("Contents"); tap("Comments",exact=True,must=False); time.sleep(1); shot("comments"); say("  ",texts()[:300])
@test("net")
def usage_figures():
    adb("root"); time.sleep(3); sh("pm clear "+PKG); start(); time.sleep(5); say("  ",sh("logcat -d -v brief -s ORTTelemetry onnxruntime | head -60")); say(sh(f"cat /proc/$(pidof {PKG})/maps | grep -oE '[^/]*\\.so' | grep -E 'onnx|pdfium' | sort | uniq -c"))
    tap("Skip",20); scanned(); recognised() ; time.sleep(60); say(sh(f"find /data/data/{PKG} -newermt '2020-01-01' -type f | head -40")); say(sh("logcat -d -v brief -s onnxruntime | tail -20")); say(sh(f"grep $(dumpsys package {PKG} | grep -m1 -oE 'uid=[0-9]+|appId=[0-9]+' | cut -d= -f2) /proc/net/tcp /proc/net/tcp6"))
    sh("input keyevent KEYCODE_HOME"); time.sleep(40); say(sh(f"find /data/data/{PKG} -type f | head -40"))
import side_scenes, aloud_scenes
if __name__=="__main__": run(sys.argv[1],sys.argv[2].split(",") if len(sys.argv)>2 and sys.argv[2] else None)
