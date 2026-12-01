package com.tablet.bubbleanything;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class BubbleHook implements IXposedHookLoadPackage {

    private static final String TAG = "[BubbleAnything] ";

    private static final Set<String> TARGET_PACKAGES = new HashSet<String>(Arrays.asList(
            "com.android.systemui",
            "com.google.android.apps.nexuslauncher",
            "com.android.launcher3",
            "android"
    ));

    private static final String[] TARGET_CLASSES = new String[]{
            "com.android.wm.shell.Flags",
            "com.android.wm.shell.FeatureFlagsImpl",
            "com.android.wm.shell.shared.bubbles.BubbleAnythingFlagHelper",
            "com.android.wm.shell.bubbles.BubbleController",
            "com.android.launcher3.Flags",
            "com.android.launcher3.FeatureFlagsImpl",
            "com.android.window.flags.Flags",
            "com.android.window.flags.FeatureFlagsImpl",
            "com.android.systemui.Flags",
            "com.android.systemui.FeatureFlagsImpl"
    };

    private static final Set<String> FORCE_TRUE_METHODS = new HashSet<String>(Arrays.asList(
            "enablecreateanybubble",
            "enablecreateanybubblewithforceexcludedfromrecents",
            "enablebubbleanything",
            "isbubbleanythingenabled",
            "enablebubblebar",
            "enableroottaskforbubble",
            "enablebubbleroottask"
    ));

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (lpparam == null || lpparam.packageName == null) {
            return;
        }
        if (!TARGET_PACKAGES.contains(lpparam.packageName)) {
            return;
        }

        int hookedCount = 0;
        for (String className : TARGET_CLASSES) {
            try {
                Class<?> clazz = Class.forName(className, false, lpparam.classLoader);
                hookedCount += hookMatchingMethods(lpparam.packageName, clazz);
            } catch (ClassNotFoundException ignored) {
                // Expected for classes belonging to other packages
            } catch (Throwable t) {
                XposedBridge.log(TAG + "Error inspecting " + className + " in " + lpparam.packageName + ": " + t);
            }
        }

        XposedBridge.log(TAG + "Loaded in " + lpparam.packageName + " | total hooked methods: " + hookedCount);
    }

    private int hookMatchingMethods(String pkg, Class<?> clazz) {
        int count = 0;
        Method[] methods;
        try {
            methods = clazz.getDeclaredMethods();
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

                String nameLower = m.getName().toLowerCase(Locale.US);
                Boolean overrideValue = null;

                if (nameLower.contains("disablebubbleanything")) {
                    overrideValue = Boolean.FALSE;
                } else if (FORCE_TRUE_METHODS.contains(nameLower)) {
                    overrideValue = Boolean.TRUE;
                }

                if (overrideValue != null) {
                    XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(overrideValue));
                    XposedBridge.log(TAG + "Hooked " + clazz.getName() + "." + m.getName()
                            + "() in " + pkg + " -> " + overrideValue);
                    count++;
                }
            } catch (Throwable t) {
                XposedBridge.log(TAG + "Failed hooking " + clazz.getName() + "." + m.getName() + ": " + t);
            }
        }
        return count;
    }
}
