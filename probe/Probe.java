import com.sun.jna.*;
import com.sun.jna.Function;
import com.sun.jna.ptr.*;
import java.nio.file.*;

public class Probe {
    static Pointer table;
    static Function f(int i) { return Function.getFunction(table.getPointer((long) i * 8), Function.C_CONVENTION, "UTF-8"); }
    static void check(int i, Object... a) {
        Pointer s = f(i).invokePointer(a);
        if (s != null) throw new IllegalStateException(f(2).invokePointer(new Object[]{s}).getString(0));
    }
    static Pointer make(int i, Object... a) {
        PointerByReference r = new PointerByReference();
        Object[] b = java.util.Arrays.copyOf(a, a.length + 1); b[a.length] = r;
        check(i, b); return r.getValue();
    }
    static void say(String s) { System.err.println(System.currentTimeMillis() % 1000000 + " " + s); System.err.flush(); }
    static void where(String n) {
        NativeLibrary k = NativeLibrary.getInstance("kernel32");
        Pointer h = k.getFunction("GetModuleHandleW").invokePointer(new Object[]{new WString(n)});
        if (h == null) { say(n + " not loaded"); return; }
        char[] c = new char[500]; int l = k.getFunction("GetModuleFileNameW").invokeInt(new Object[]{h, c, 500});
        say(n + " " + new String(c, 0, l));
    }
    static void modules() { for (String n : new String[]{"msvcp140.dll", "msvcp140_1.dll", "vcruntime140.dll", "vcruntime140_1.dll"}) where(n); }
    public static void main(String[] a) throws Exception {
        String dll = Path.of(a[0]).toAbsolutePath().toString(), mode = a[2];
        if (mode.contains("name")) { Path q = Files.createTempFile("jna", ".dll"); Files.copy(Path.of(dll), q, StandardCopyOption.REPLACE_EXISTING); dll = q.toString(); }
        byte[] model = Files.readAllBytes(Path.of(a[1]));
        say("MODE " + mode); modules();
        if (mode.contains("jvm")) { System.load(dll); say("loaded by the JVM"); }
        NativeLibrary lib = NativeLibrary.getInstance(dll); say("loaded"); modules();
        Pointer base = lib.getFunction("OrtGetApiBase").invokePointer(new Object[0]);
        table = Function.getFunction(base.getPointer(0)).invokePointer(new Object[]{11});
        say("table"); Pointer env = make(3, 2, "pdf-app"); say("env");
        if (!mode.contains("telemetry")) { check(6, env); say("telemetry off"); }
        Pointer o = make(10); check(24, o, 2); check(19, o); check(17, o); say("options");
        try { Memory bad = new Memory(100); bad.clear(); make(8, env, bad, 100L, o); } catch (IllegalStateException e) { say("bad model: " + e.getMessage()); }
        Memory m = new Memory(model.length); m.write(0, model, 0, model.length);
        Pointer s = make(8, env, m, (long) model.length, o); say("session");
        f(100).invokeVoid(new Object[]{o});
        Pointer mem = make(69, 1, 0);
        long[] shape = {1, 3, 320, 320}; Memory d = new Memory(4L * 3 * 320 * 320); d.clear();
        Pointer t = make(49, mem, d, d.size(), shape, 4L, 1); say("tensor");
        Memory in = new Memory(2); in.setString(0, "x"); Memory ins = new Memory(8); ins.setPointer(0, in);
        Memory ou = new Memory(20); ou.setString(0, "fetch_name_0"); Memory ous = new Memory(8); ous.setPointer(0, ou);
        PointerByReference out = new PointerByReference();
        check(9, s, null, ins, new PointerByReference(t), 1L, ous, 1L, out); say("run");
        f(96).invokeVoid(new Object[]{out.getValue()}); f(96).invokeVoid(new Object[]{t});
        f(95).invokeVoid(new Object[]{s}); f(94).invokeVoid(new Object[]{mem}); say("released");
        if (mode.contains("env")) { f(92).invokeVoid(new Object[]{env}); say("env released"); }
        say("leaving");
    }
}
