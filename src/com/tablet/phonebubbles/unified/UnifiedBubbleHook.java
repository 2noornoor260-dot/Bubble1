package com.tablet.phonebubbles.unified;

import android.graphics.Rect;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class UnifiedBubbleHook implements IXposedHookLoadPackage {

    private static final String TAG = "[PhoneBubbles] ";
    private static final Set<String> HOOKED_DYNAMIC_CLASSES =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        String pkg = lpparam.packageName;
        if ("com.android.systemui".equals(pkg)) {
            hookSystemUI(lpparam.classLoader);
        } else if ("com.google.android.apps.nexuslauncher".equals(pkg)
                || "com.android.launcher3".equals(pkg)) {
            hookLauncher(pkg, lpparam.classLoader);
        }
    }

    private void hookSystemUI(ClassLoader cl) {
        int hooks = 0;

        // 1. Enable App Bubbles & disable Bubble Bar in BubbleFeatureConfigImpl / FlagHelper
        String[] featureClasses = {
                "com.android.wm.shell.shared.bubbles.BubbleFeatureConfigImpl",
                "com.android.wm.shell.bubbles.BubbleFeatureConfigImpl",
                "com.android.wm.shell.shared.bubbles.BubbleAnythingFlagHelper"
        };
        for (String clsName : featureClasses) {
            Class<?> c = XposedHelpers.findClassIfExists(clsName, cl);
            if (c != null) {
                hooks += hookFeatureConfigClass(c, "systemui");
            }
        }

        // 2. Force BubbleController to NEVER enter BubbleBar mode and always build BubbleStackView
        Class<?> ctrlClass = XposedHelpers.findClassIfExists("com.android.wm.shell.bubbles.BubbleController", cl);
        if (ctrlClass != null) {
            hooks += safeHookAll(ctrlClass, "isShowingAsBubbleBar", XC_MethodReplacement.returnConstant(Boolean.FALSE));

            hooks += safeHookAll(ctrlClass, "setLauncherHasBubbleBar", new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null && param.args.length > 0 && param.args[0] instanceof Boolean) {
                        param.args[0] = Boolean.FALSE;
                    }
                    setBoolSafe(param.thisObject, "mLauncherHasBubbleBar", false);
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    setBoolSafe(param.thisObject, "mLauncherHasBubbleBar", false);
                }
            });

            hooks += safeHookAll(ctrlClass, "registerBubbleStateListener", XC_MethodReplacement.DO_NOTHING);

            XC_MethodHook enforceStackMode = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    setBoolSafe(param.thisObject, "mLauncherHasBubbleBar", false);
                    Object pos = getObjSafe(param.thisObject, "mBubblePositioner");
                    if (pos != null) {
                        setBoolSafe(pos, "mShowingInBubbleBar", false);
                    }
                }
            };
            hooks += safeHookAll(ctrlClass, "setUpBubbleViewsForMode", enforceStackMode);
            hooks += safeHookAll(ctrlClass, "ensureBubbleViewsAndWindowCreated", enforceStackMode);

            hooks += safeHookAllConstructors(ctrlClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    setBoolSafe(param.thisObject, "mLauncherHasBubbleBar", false);
                    Object cfg = getObjSafe(param.thisObject, "mFeatureConfig");
                    if (cfg != null) {
                        hookFeatureConfigClass(cfg.getClass(), "systemui-runtime");
                    }
                }
            });
        }

        // 3. Force DeviceConfig (in com.android.wm.shell.shared.bubbles!) to Phone mode
        Class<?> devCfgClass = XposedHelpers.findClassIfExists("com.android.wm.shell.shared.bubbles.DeviceConfig", cl);
        if (devCfgClass != null) {
            hooks += safeHookAll(devCfgClass, "isLargeScreen", XC_MethodReplacement.returnConstant(Boolean.FALSE));
            hooks += safeHookAll(devCfgClass, "isSmallTablet", XC_MethodReplacement.returnConstant(Boolean.FALSE));

            XC_MethodHook patchDevCfgInstance = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    patchDeviceConfigObject(param.thisObject);
                }
            };
            hooks += safeHookAllConstructors(devCfgClass, patchDevCfgInstance);

            XC_MethodHook patchDevCfgResult = new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    patchDeviceConfigObject(param.getResult());
                }
            };
            hooks += safeHookAll(devCfgClass, "copy", patchDevCfgResult);
            hooks += safeHookAll(devCfgClass, "copy$default", patchDevCfgResult);
        }

        // 4. Force BubblePositioner to horizontal top-aligned phone layout + clean landscape width
        Class<?> posClass = XposedHelpers.findClassIfExists("com.android.wm.shell.bubbles.BubblePositioner", cl);
        if (posClass != null) {
            hooks += safeHookAll(posClass, "showBubblesVertically", XC_MethodReplacement.returnConstant(Boolean.FALSE));

            XC_MethodHook patchPosHook = new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if (param.args != null) {
                        for (Object arg : param.args) {
                            if (arg != null && arg.getClass().getName().endsWith(".DeviceConfig")) {
                                patchDeviceConfigObject(arg);
                            }
                        }
                    }
                }

                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    setBoolSafe(param.thisObject, "mShowingInBubbleBar", false);
                    Object devCfg = getObjSafe(param.thisObject, "mDeviceConfig");
                    patchDeviceConfigObject(devCfg);
                }
            };
            hooks += safeHookAllConstructors(posClass, patchPosHook);
            hooks += safeHookAll(posClass, "update", patchPosHook);

            // Keep expanded bubble window comfortable width in tablet landscape
            hooks += safeHookAll(posClass, "getExpandedViewContainerPadding", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object res = param.getResult();
                    if (!(res instanceof int[])) {
                        return;
                    }
                    int[] padding = (int[]) res;
                    if (padding.length < 2) {
                        return;
                    }
                    Rect screenRect = (Rect) getObjSafe(param.thisObject, "mScreenRect");
                    if (screenRect == null || screenRect.width() <= 0 || screenRect.height() <= 0) {
                        screenRect = (Rect) getObjSafe(param.thisObject, "mPositionRect");
                    }
                    if (screenRect == null) {
                        return;
                    }
                    int w = screenRect.width();
                    int h = screenRect.height();
                    if (w > h) {
                        int targetW = (int) (h * 0.85f);
                        int minW = (int) (w * 0.42f);
                        int maxW = (int) (w * 0.58f);
                        if (targetW < minW) targetW = minW;
                        if (targetW > maxW) targetW = maxW;
                        int sidePad = (w - targetW) / 2;
                        if (sidePad > padding[0] && sidePad > padding[1]) {
                            padding[0] = sidePad;
                            padding[1] = sidePad;
                        }
                    }
                }
            });
        }

        XposedBridge.log(TAG + "Loaded in com.android.systemui | hooked count: " + hooks);
    }

    private void hookLauncher(String pkg, ClassLoader cl) {
        int hooks = 0;

        // 1. Hook known BubbleFeatureConfig / ActivityContext / Taskbar / Launcher classes
        String[] launcherClasses = {
                "com.android.wm.shell.shared.bubbles.BubbleFeatureConfigImpl",
                "com.android.launcher3.taskbar.TaskbarActivityContext",
                "com.android.launcher3.util.BaseContext",
                "com.android.launcher3.views.ActivityContext",
                "com.android.launcher3.Launcher",
                "com.android.launcher3.uioverrides.QuickstepLauncher",
                "com.google.android.apps.nexuslauncher.NexusLauncherActivity"
        };

        for (String clsName : launcherClasses) {
            Class<?> c = XposedHelpers.findClassIfExists(clsName, cl);
            if (c != null) {
                hooks += hookLauncherClassHierarchy(c, pkg);
            }
        }

        // 2. Dynamically hook runtime mBubbleFeatureConfig inside TaskbarActivityContext (handles R8 obfuscation)
        Class<?> tacClass = XposedHelpers.findClassIfExists("com.android.launcher3.taskbar.TaskbarActivityContext", cl);
        if (tacClass != null) {
            hooks += safeHookAllConstructors(tacClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    Object cfg = getObjSafe(param.thisObject, "mBubbleFeatureConfig");
                    if (cfg != null) {
                        hookFeatureConfigClass(cfg.getClass(), pkg + "-runtime");
                    }
                }
            });
        }

        // 3. Also inspect BubbleFeatureConfig field on Launcher / BaseContext if present
        Class<?> launcherClass = XposedHelpers.findClassIfExists("com.android.launcher3.Launcher", cl);
        if (launcherClass != null) {
            hooks += safeHookAllConstructors(launcherClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    inspectAndHookFeatureConfigFields(param.thisObject, pkg + "-launcher");
                }
            });
        }

        XposedBridge.log(TAG + "Loaded in " + pkg + " | hooked count: " + hooks);
    }

    private int hookLauncherClassHierarchy(Class<?> startClass, String pkg) {
        int count = 0;
        Class<?> curr = startClass;
        while (curr != null && curr != Object.class) {
            String key = pkg + ":" + curr.getName();
            if (HOOKED_DYNAMIC_CLASSES.add(key)) {
                count += hookFeatureConfigMethodsDirectly(curr, pkg);
            }
            curr = curr.getSuperclass();
        }
        return count;
    }

    private int hookFeatureConfigClass(Class<?> c, String tag) {
        String key = tag + ":" + c.getName();
        if (!HOOKED_DYNAMIC_CLASSES.add(key)) {
            return 0;
        }
        return hookFeatureConfigMethodsDirectly(c, tag);
    }

    private int hookFeatureConfigMethodsDirectly(Class<?> c, String tag) {
        int count = 0;
        Method[] methods;
        try {
            methods = c.getDeclaredMethods();
        } catch (Throwable t) {
            return 0;
        }
        for (Method m : methods) {
            try {
                int mods = m.getModifiers();
                if (Modifier.isAbstract(mods) || Modifier.isNative(mods)) {
                    continue;
                }
                if (m.getReturnType() != boolean.class) {
                    continue;
                }
                String name = m.getName();
                Boolean override = null;
                if ("areAppBubblesSupported".equals(name)
                        || "enableCreateAnyBubble".equals(name)
                        || "enableBubbleAnything".equals(name)) {
                    override = Boolean.TRUE;
                } else if ("isBubbleBarEnabled".equals(name)
                        || "enableBubbleBar".equals(name)
                        || "disableBubbleAnythingDesktopWindowing".equals(name)) {
                    override = Boolean.FALSE;
                }
                if (override != null) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(override));
                    XposedBridge.log(TAG + "Hooked " + c.getName() + "." + name + "() in " + tag + " -> " + override);
                    count++;
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "Error hooking " + c.getName() + "." + m.getName() + ": " + t);
            }
        }
        return count;
    }

    private void inspectAndHookFeatureConfigFields(Object instance, String tag) {
        if (instance == null) return;
        Class<?> curr = instance.getClass();
        while (curr != null && curr != Object.class) {
            try {
                for (Field f : curr.getDeclaredFields()) {
                    String typeName = f.getType().getName();
                    if (typeName.contains("BubbleFeatureConfig")) {
                        f.setAccessible(true);
                        Object val = f.get(instance);
                        if (val != null) {
                            hookFeatureConfigClass(val.getClass(), tag);
                        }
                    }
                }
            } catch (Throwable ignored) {
            }
            curr = curr.getSuperclass();
        }
    }

    private void patchDeviceConfigObject(Object devCfg) {
        if (devCfg == null) return;
        setBoolSafe(devCfg, "isLargeScreen", false);
        setBoolSafe(devCfg, "mIsLargeScreen", false);
        setBoolSafe(devCfg, "isSmallTablet", false);
        setBoolSafe(devCfg, "mIsSmallTablet", false);
    }

    private int safeHookAll(Class<?> c, String methodName, XC_MethodHook hook) {
        try {
            Set<XC_MethodHook.Unhook> res = XposedBridge.hookAllMethods(c, methodName, hook);
            int n = (res != null) ? res.size() : 0;
            if (n > 0) {
                XposedBridge.log(TAG + "Hooked " + c.getName() + "." + methodName + " (x" + n + ")");
            }
            return n;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed hooking " + c.getName() + "." + methodName + ": " + t);
            return 0;
        }
    }

    private int safeHookAllConstructors(Class<?> c, XC_MethodHook hook) {
        try {
            Set<XC_MethodHook.Unhook> res = XposedBridge.hookAllConstructors(c, hook);
            int n = (res != null) ? res.size() : 0;
            if (n > 0) {
                XposedBridge.log(TAG + "Hooked " + c.getName() + ".<init> (x" + n + ")");
            }
            return n;
        } catch (Throwable t) {
            XposedBridge.log(TAG + "Failed hooking " + c.getName() + ".<init>: " + t);
            return 0;
        }
    }

    private void setBoolSafe(Object obj, String fieldName, boolean val) {
        if (obj == null) return;
        try {
            XposedHelpers.setBooleanField(obj, fieldName, val);
        } catch (Throwable ignored) {
        }
    }

    private Object getObjSafe(Object obj, String fieldName) {
        if (obj == null) return null;
        try {
            return XposedHelpers.getObjectField(obj, fieldName);
        } catch (Throwable ignored) {
            return null;
        }
    }
}
