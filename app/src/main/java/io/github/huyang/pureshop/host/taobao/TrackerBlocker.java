package io.github.huyang.pureshop.host.taobao;

import io.github.huyang.pureshop.core.HookKit;
import io.github.huyang.pureshop.core.HookState;
import io.github.huyang.pureshop.core.PrefsStore;
import io.github.huyang.pureshop.core.State;

import io.github.libxposed.api.XposedModule;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Optional UT analytics and UTDID upload suppressor (both default OFF).
 * Never alters UTDID generation or reads, only stops outbound upload calls.
 */
public final class TrackerBlocker {
    public static final String F_TRACK = "ut_track";
    public static final String F_UTDID = "utdid_upload";

    private static final String CLS_UT = "com.ut.mini.UTTracker";
    private static final String CLS_UTDID = "com.ta.audid.upload.UtdidUploadTask";

    private TrackerBlocker() {}

    public static void install(XposedModule module, ClassLoader cl) {
        installUt(module, cl);
        installUtdid(module, cl);
    }

    private static void installUt(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_UT);
        if (cls == null) {
            HookState.failed(F_TRACK, "UT 统计上报拦截", "UTTracker", "类不存在");
            return;
        }
        for (String name : new String[]{"send", "sendLog"}) {
            List<Method> ms = HookKit.findAllByName(cls, name);
            if (ms.isEmpty()) {
                HookState.failed(F_TRACK, "UT 统计上报拦截", name, "方法不存在");
                continue;
            }
            for (Method m : ms) {
                if (m.getReturnType() != Void.TYPE) continue;
                String label = name + "/" + m.getParameterCount();
                HookKit.installMethod(
                    module, F_TRACK, "UT 统计上报拦截", label, m,
                    HookKit.skipVoid(F_TRACK, m,
                        () -> PrefsStore.getBool(State.appContext, State.KEY_BLOCK_TRACK, false),
                        "已拦截 UT 上报: " + label)
                );
            }
        }
    }

    private static void installUtdid(XposedModule module, ClassLoader cl) {
        Class<?> cls = HookKit.loadClass(cl, CLS_UTDID);
        if (cls == null) {
            HookState.failed(F_UTDID, "UTDID 指纹上传拦截", "UtdidUploadTask", "类不存在");
            return;
        }
        for (String name : new String[]{"upload", "uploadFromCache", "run"}) {
            List<Method> ms = HookKit.findAllByName(cls, name);
            if (ms.isEmpty()) {
                HookState.failed(F_UTDID, "UTDID 指纹上传拦截", name, "方法不存在");
                continue;
            }
            for (Method m : ms) {
                if (m.getReturnType() != Void.TYPE) continue;
                String label = name + "/" + m.getParameterCount();
                HookKit.installMethod(
                    module, F_UTDID, "UTDID 指纹上传拦截", label, m,
                    HookKit.skipVoid(F_UTDID, m,
                        () -> PrefsStore.getBool(State.appContext, State.KEY_BLOCK_UTDID, false),
                        "已拦截 UTDID 上传: " + label)
                );
            }
        }
    }
}
