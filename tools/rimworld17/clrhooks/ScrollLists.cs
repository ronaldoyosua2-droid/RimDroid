// Tells the on-screen controls when the player has a long list open (trade, bills, a mod's window), so
// that the scroll control can come up by itself. RimWorld and nearly all mods draw such lists through
// Verse.Widgets.BeginScrollView; a Harmony prefix there (with the Harmony the player's mods brought:
// none is loaded here) notes the list. Only looks, never changes anything the game does.
//
// Counted: a list longer than its box, drawn inside a window. Not counted: what is always on the main
// screen, i.e. drawn outside any window (the resource readout) or in an "immediate" window other than
// an inspect tab. The answer is one list as a box in 0..1 of the screen: the one under the pointer,
// else the biggest. ClrActivity.scrollList unpacks it.
using System;
using System.Diagnostics;
using System.Reflection;

public static class RimDroidScrollLists
{
    const BindingFlags Any = BindingFlags.Public | BindingFlags.NonPublic | BindingFlags.Static | BindingFlags.Instance;
    const long SampleEveryMs = 100, KeepMs = 350;

    static Action<int, string> log;
    static Action<long> send;
    static Assembly game;
    static bool tried;          // one attempt per run, successful or not
    static bool failed;
    static Func<bool> dataLoaded;

    static Func<object> windowStack, currentEvent;
    static FieldInfo drawnWindow, inspectDef;
    static Type immediateWindow, vector2;
    static MethodInfo tabWindow, openTab, selector, numSelected;
    static MethodInfo rectX, rectY, rectW, rectH, mousePos, toScreen, screenW, screenH;
    static FieldInfo vecX, vecY;

    static readonly Stopwatch clock = Stopwatch.StartNew();
    static bool sampling;
    static int samplePolls;
    static long sampleStart = -SampleEveryMs, foundAt = -KeepMs - 1, sent;
    static long best;           // packed, 0 none
    static float bestArea;
    static bool bestUnderPointer;

    public static void Setup(Assembly gameAssembly, Action<int, string> logger, Action<long> sender)
    {
        game = gameAssembly; log = logger; send = sender;
    }

    /// Once a frame on the game's thread.
    public static void Poll()
    {
        if (failed || game == null) return;
        if (!tried) { TryInstall(); return; }
        long now = clock.ElapsedMilliseconds;
        if (sampling)
        {
            // Two polls apart lies at least one whole frame of the game's drawing.
            if (++samplePolls < 2) return;
            sampling = false;
            if (best != 0) { foundAt = now; Send(best); }
            else if (now - foundAt > KeepMs) Send(0);
        }
        else if (now - sampleStart >= SampleEveryMs)
        {
            sampleStart = now;
            best = 0; bestArea = 0; bestUnderPointer = false; samplePolls = 0;
            sampling = true;
        }
    }

    static void Send(long value)
    {
        if (value == sent) return;
        sent = value;
        send(value);
    }

    static void TryInstall()
    {
        try
        {
            if (dataLoaded == null)
            {
                MethodInfo loaded = Getter(game.GetType("Verse.PlayDataLoader", true), "Loaded");
                dataLoaded = (Func<bool>)Delegate.CreateDelegate(typeof(Func<bool>), loaded);
            }
            if (!dataLoaded()) return;   // mods are still loading
            tried = true;
            Assembly harmony = null;
            foreach (Assembly a in AppDomain.CurrentDomain.GetAssemblies())
                if (!a.IsDynamic && a.GetName().Name == "0Harmony") { harmony = a; break; }
            if (harmony == null) { failed = true; log(4, "scroll lists: no Harmony among the mods, off"); return; }
            Bind();
            MethodInfo target = null;
            foreach (MethodInfo m in game.GetType("Verse.Widgets", true).GetMethods(BindingFlags.Public | BindingFlags.Static))
            {
                ParameterInfo[] p = m.GetParameters();
                if (m.Name == "BeginScrollView" && p.Length >= 3 && p[0].ParameterType == rectX.DeclaringType
                    && p[2].ParameterType == rectX.DeclaringType) { target = m; break; }
            }
            if (target == null) throw new MissingMethodException("Verse.Widgets.BeginScrollView");
            Patch(harmony, target);
            log(4, "scroll lists: watching (Harmony " + harmony.GetName().Version + ")");
        }
        catch (Exception e) { Fail(e); }
    }

    static void Bind()
    {
        Type find = game.GetType("Verse.Find", true), stack = game.GetType("Verse.WindowStack", true);
        windowStack = (Func<object>)Delegate.CreateDelegate(typeof(Func<object>), Getter(find, "WindowStack"));
        drawnWindow = stack.GetField("currentlyDrawnWindow", Any) ?? throw new MissingFieldException("currentlyDrawnWindow");
        immediateWindow = game.GetType("Verse.ImmediateWindow", true);

        MethodInfo begin = null;
        foreach (MethodInfo m in game.GetType("Verse.Widgets", true).GetMethods(BindingFlags.Public | BindingFlags.Static))
            if (m.Name == "BeginScrollView") { begin = m; break; }
        if (begin == null) throw new MissingMethodException("Verse.Widgets.BeginScrollView");
        Type rect = begin.GetParameters()[0].ParameterType;
        Assembly unity = rect.Assembly;
        rectX = Getter(rect, "x"); rectY = Getter(rect, "y");
        rectW = Getter(rect, "width"); rectH = Getter(rect, "height");
        Type evt = unity.GetType("UnityEngine.Event", true);
        currentEvent = (Func<object>)Delegate.CreateDelegate(typeof(Func<object>), Getter(evt, "current"));
        mousePos = Getter(evt, "mousePosition");
        vector2 = mousePos.ReturnType;
        vecX = vector2.GetField("x", Any); vecY = vector2.GetField("y", Any);
        toScreen = unity.GetType("UnityEngine.GUIUtility", true).GetMethod("GUIToScreenPoint", Any, null, new[] { vector2 }, null)
            ?? throw new MissingMethodException("GUIToScreenPoint");
        Type screen = unity.GetType("UnityEngine.Screen", true);
        screenW = Getter(screen, "width"); screenH = Getter(screen, "height");

        // Inspect tabs (bills, storage, gear): immediate windows, told apart by "a tab is open and
        // something is selected". Without these the lists in real windows still count.
        try
        {
            inspectDef = game.GetType("RimWorld.MainButtonDefOf", true).GetField("Inspect", Any);
            tabWindow = Getter(inspectDef.FieldType, "TabWindow");
            openTab = Getter(game.GetType("RimWorld.MainTabWindow_Inspect", true), "OpenTabType");
            selector = Getter(find, "Selector");
            numSelected = Getter(selector.ReturnType, "NumSelected");
        }
        catch (Exception e)
        {
            inspectDef = null;
            log(5, "scroll lists: inspect tabs left out: " + e.GetBaseException().Message);
        }
    }

    static MethodInfo Getter(Type t, string property)
    {
        return t.GetProperty(property, Any)?.GetGetMethod(true) ?? throw new MissingMemberException(t.FullName, property);
    }

    static void Patch(Assembly harmony, MethodInfo target)
    {
        Type harmonyType = harmony.GetType("HarmonyLib.Harmony", true), methodType = harmony.GetType("HarmonyLib.HarmonyMethod", true);
        object prefix = methodType.GetConstructor(new[] { typeof(MethodInfo) })
            .Invoke(new object[] { typeof(RimDroidScrollLists).GetMethod(nameof(BeforeScrollView)) });
        foreach (MethodInfo m in harmonyType.GetMethods())
        {
            ParameterInfo[] p = m.GetParameters();
            if (m.Name != "Patch" || p.Length < 2 || p[0].ParameterType != typeof(MethodBase) || p[1].ParameterType != methodType) continue;
            object[] args = new object[p.Length];
            args[0] = target;
            args[1] = prefix;
            m.Invoke(Activator.CreateInstance(harmonyType, "rimdroid.scrolllists"), args);
            return;
        }
        throw new MissingMethodException("Harmony.Patch");
    }

    /// Harmony prefix of Widgets.BeginScrollView(Rect outRect, ref Vector2 position, Rect viewRect, ...).
    public static void BeforeScrollView(object __0, object __2)
    {
        if (!sampling || failed) return;
        try
        {
            float w = F(rectW, __0), h = F(rectH, __0);
            if (h <= 1f || w <= 1f || F(rectH, __2) <= h + 1f || !InCountedWindow()) return;
            float x = F(rectX, __0), y = F(rectY, __0);
            int sw = (int)screenW.Invoke(null, null), sh = (int)screenH.Invoke(null, null);
            if (sw <= 0 || sh <= 0) return;
            // On screen, with the UI scale, the window's place and any outer list's position in it.
            object a = OnScreen(x, y), b = OnScreen(x + w, y + h);
            float x0 = Unit((float)vecX.GetValue(a) / sw), y0 = Unit((float)vecY.GetValue(a) / sh);
            float x1 = Unit((float)vecX.GetValue(b) / sw), y1 = Unit((float)vecY.GetValue(b) / sh);
            float area = (x1 - x0) * (y1 - y0);
            if (y1 - y0 < .06f || x1 - x0 < .04f) return;   // off screen, or too small to be meant
            object mouse = mousePos.Invoke(currentEvent(), null);
            float mx = (float)vecX.GetValue(mouse), my = (float)vecY.GetValue(mouse);
            bool under = mx >= x && mx < x + w && my >= y && my < y + h;
            if (bestUnderPointer && !under) return;
            if (under == bestUnderPointer && !under && area <= bestArea) return;   // under the pointer: the innermost, drawn last
            bestUnderPointer = under;
            bestArea = area;
            best = 1L | Pack(x0) << 1 | Pack(y0) << 15 | Pack(x1) << 29 | Pack(y1) << 43;
        }
        catch (Exception e) { Fail(e); }
    }

    static bool InCountedWindow()
    {
        object stack = windowStack();
        object window = stack == null ? null : drawnWindow.GetValue(stack);
        if (window == null) return false;
        if (!immediateWindow.IsInstanceOfType(window)) return true;
        if (inspectDef == null) return false;
        object def = inspectDef.GetValue(null), tab = def == null ? null : tabWindow.Invoke(def, null);
        if (tab == null || !openTab.DeclaringType.IsInstanceOfType(tab) || openTab.Invoke(tab, null) == null) return false;
        object sel = selector.Invoke(null, null);
        return sel != null && (int)numSelected.Invoke(sel, null) > 0;
    }

    static object OnScreen(float x, float y)
    {
        object v = Activator.CreateInstance(vector2);
        vecX.SetValue(v, x);
        vecY.SetValue(v, y);
        return toScreen.Invoke(null, new[] { v });
    }

    static float F(MethodInfo getter, object rect) { return (float)getter.Invoke(rect, null); }
    static float Unit(float v) { return v < 0f ? 0f : v > 1f ? 1f : v; }
    static long Pack(float unit) { return (long)(unit * 16383f); }

    static void Fail(Exception e)
    {
        failed = true;
        sampling = false;
        log(5, "scroll lists: off: " + e.GetBaseException().GetType().Name + ": " + e.GetBaseException().Message);
        try { Send(0); } catch { }
    }
}
