from phone import *
import sys
G="Travel guide.pdf"; L="Long report.pdf"
def session():
    o=sh("dumpsys media_session"); i=o.find("read-aloud"); s=o[i:i+2500] if i>=0 else ""
    st=re.search(r"state=PlaybackState \{state=(\w+)",s); d=re.search(r"description=([^\n]*)",s)
    return (st[1] if st else None),(d[1] if d else None)
def playing(): st,_=session(); return st in("PLAYING","3") 
def paused(): st,_=session(); return st in("PAUSED","2")
def wait(name,f,t=20):
    e=time.time()+t
    while time.time()<e:
        if f(): return ok(name,True)
        time.sleep(.7)
    say("   session",session()); return ok(name,False)
def svc():
    o=sh(f"dumpsys activity services {PKG}"); m=re.search(r"isForeground=(\w+)[^\n]*",o); return m[0] if m else "no service"
def tts(): return sh("logcat -d -v brief | grep -iE 'tts|TextToSpeech' | tail -25")
def begin(f=G):
    fresh()
    if int(sh('getprop ro.build.version.sdk'))<30: tap('Skip',4,must=False); tap('Try the sample')
    else: view(f)
    see("1 of",12); tap("More",exact=True); tap("Read aloud")
@test("aloud")
def voices():
    say("  engine:",sh("settings get secure tts_default_synth").strip(),"|",sh("pm list packages | grep -i tts").strip()," sdk ",sh("getprop ro.build.version.release").strip())
    begin(); time.sleep(4); shot("started"); say("  ",texts()[:400]); say("  session",session(),svc()); say(tts())
    wait("speaks",playing); see("Pause"); say("  audio:",sh("dumpsys audio | grep -iE 'AudioPlaybackConfiguration.*(SPEECH|MEDIA)|muted' | tail -14"))
    time.sleep(6); shot("later"); tap("Voice and speed"); time.sleep(1.5); shot("voices"); say("  ",texts()[:700]); back(); see("Pause")
    tap("Next sentence"); tap("Next sentence"); shot("skipped"); tap("Pause"); wait("pauses",paused); tap("Play"); wait("plays",playing)
    tap("Stop reading"); time.sleep(1); ok("no session left",session()[0] is None); ok("no service left",svc()=="no service"); shot("stopped")
@test("aloud")
def screen_off():
    begin(L); wait("speaks",playing); d0=session()[1]; time.sleep(3); shot("before")
    sh("input keyevent KEYCODE_HOME"); time.sleep(5); ok("plays behind the home screen",playing()); say("  ",svc())
    sh("cmd statusbar expand-notifications"); time.sleep(2); shot("shade"); say("  ",[n.t or n.d for n in tree() if n.p=="com.android.systemui" and (n.t or n.d)][:40])
    tap("Pause",4,must=False); wait("pauses from the notification",paused,6); tap("Play",4,must=False); wait("plays from the notification",playing,6); sh("cmd statusbar collapse"); 
    sh("input keyevent 223"); time.sleep(1); say("  screen:",sh("dumpsys power | grep mWakefulness=").strip()); s0=sh("logcat -d | grep -c onUtterance"); time.sleep(75)
    ok("plays with the screen off",playing()); d1=session()[1]; say("  from",d0,"to",d1," wake locks:",sh("dumpsys power | grep -i pdfapp").strip()); ok("has read on",d0!=d1)
    sh("input keyevent 224"); time.sleep(1); shot("lock-screen"); sh("input keyevent 82; wm dismiss-keyguard"); time.sleep(1); start(); time.sleep(2); shot("back-in-app"); say("  ",texts()[:300])
    for k,n,f in ((127,"pause key",paused),(126,"play key",playing),(85,"headset button",paused),(85,"headset button again",playing)): sh(f"input keyevent {k}"); wait(n,f,6)
    a=session()[1]; sh("input keyevent 87"); time.sleep(1); ok("next key keeps it playing",playing())
@test("aloud")
def call():
    begin(L); wait("speaks",playing); time.sleep(2); say("  ",adb("emu","gsm","call","5551234").strip()); wait("a call pauses it",paused,12); shot("ringing")
    time.sleep(3); say("  ",adb("emu","gsm","cancel","5551234").strip()); wait("goes on after the call",playing,15); shot("after-call")
    sh("input keyevent KEYCODE_HOME"); time.sleep(2); adb("emu","gsm","call","5551234"); wait("a call pauses it out of sight",paused,12); time.sleep(3); adb("emu","gsm","cancel","5551234"); wait("goes on out of sight",playing,15)
@test("aloud")
def offline():
    sh("cmd connectivity airplane-mode enable"); time.sleep(3); begin(); wait("speaks without a network",playing); time.sleep(8); ok("still speaks",playing()); shot("offline"); sh("cmd connectivity airplane-mode disable")
@test("aloud")
def swiped_away():
    begin(L); wait("speaks",playing); time.sleep(2); back(); see("Back to page"); shot("home"); sh("input keyevent KEYCODE_HOME"); time.sleep(2)
    m=re.search(r"taskId=(\d+)[^\n]*"+PKG.replace(".","\\."),sh("am stack list")); say("   task",m and m[1]); say("  ",sh(f"am stack remove {m[1]}") if m else sh("am stack list")[:600]); time.sleep(4); ok("stops when swiped away",session()[0] is None); say("  ",svc()); shot("gone")
@test("aloud")
def scans():
    fresh(); view("Locked statement.pdf"); typ("open123"); sh("input keyevent 66"); see("1 of",12); tap("More",exact=True); tap("Read aloud"); wait("reads a locked file",playing); shot("locked"); tap("Stop reading")
@test("aloud")
def hardened():
    say("  ",sh("cmd audio set-enable-hardening throw").strip()[:200]); begin(L); wait("speaks",playing); d0=session()[1]
    sh("input keyevent KEYCODE_HOME; input keyevent 223"); time.sleep(45); ok("plays with the screen off",playing()); say("  from",d0,"to",session()[1]); say(sh("logcat -d | grep -iE 'AudioHardening|hardening' | tail -8"))
    sh("input keyevent 127"); time.sleep(1); sh("input keyevent 126"); wait("plays again from the headset",playing,8); say(sh("cmd audio set-enable-hardening disable").strip()[:100]); sh("input keyevent 224; wm dismiss-keyguard")
run(sys.argv[1],(sys.argv[2].split(",") if len(sys.argv)>2 and sys.argv[2] else None))
