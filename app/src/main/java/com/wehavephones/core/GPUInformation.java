package com.wehavephones.core;

import android.content.Context;
import android.content.SharedPreferences;
import android.opengl.EGL14;
import android.util.Log;

import androidx.collection.ArrayMap;
import androidx.preference.PreferenceManager;

import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.egl.EGLContext;
import javax.microedition.khronos.egl.EGLDisplay;
import javax.microedition.khronos.opengles.GL10;

public abstract class GPUInformation {
    private static final String TAG = "GPUInformation";

    /** How long a caller waits for the OpenGL probe before it goes on with an unknown GPU. */
    private static final long PROBE_TIMEOUT_MS = 5000;

    private static ArrayMap<String, String> loadGPUInformation(Context context) {
        final ArrayMap<String, String> gpuInfo = new ArrayMap<>();
        gpuInfo.put("renderer", "");
        gpuInfo.put("vendor", "");
        gpuInfo.put("version", "");
        final CountDownLatch done = new CountDownLatch(1);

        Thread probe = new Thread(() -> {
            try {
                String[] strings = probeStrings();
                if (strings == null) return;
                synchronized (gpuInfo) {
                    gpuInfo.put("renderer", strings[0]);
                    gpuInfo.put("vendor", strings[1]);
                    gpuInfo.put("version", strings[2]);
                }
                PreferenceManager.getDefaultSharedPreferences(context).edit()
                    .putString("gpu_renderer", strings[0])
                    .putString("gpu_vendor", strings[1])
                    .putString("gpu_version", strings[2])
                    .apply();
            }
            catch (Throwable e) {
                Log.w(TAG, "GPU probe failed: " + e);
            }
            finally {
                done.countDown();
            }
        }, "WeHavePhonesGpuProbe");
        probe.setDaemon(true);
        probe.start();

        // A latch cannot miss a probe that finishes first, and the timeout keeps a stuck driver
        // from hanging the caller; the GPU then reads as unknown until the next probe.
        try {
            if (!done.await(PROBE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) Log.w(TAG, "GPU probe timed out");
        }
        catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        synchronized (gpuInfo) {
            return new ArrayMap<>(gpuInfo);
        }
    }

    /** Renderer, vendor and version from a throwaway surfaceless ES 2 context. Null when none can be made. */
    private static String[] probeStrings() {
        int[] attribList = new int[] {
            EGL10.EGL_SURFACE_TYPE, EGL10.EGL_PBUFFER_BIT,
            EGL10.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT,
            EGL10.EGL_RED_SIZE, 8,
            EGL10.EGL_GREEN_SIZE, 8,
            EGL10.EGL_BLUE_SIZE, 8,
            EGL10.EGL_ALPHA_SIZE, 0,
            EGL10.EGL_NONE
        };
        EGLConfig[] configs = new EGLConfig[1];
        int[] configCounts = new int[1];

        EGL10 egl = (EGL10)EGLContext.getEGL();
        EGLDisplay eglDisplay = egl.eglGetDisplay(EGL10.EGL_DEFAULT_DISPLAY);
        if (eglDisplay == EGL10.EGL_NO_DISPLAY) return null;

        int[] version = new int[2];
        if (!egl.eglInitialize(eglDisplay, version)) return null;
        if (!egl.eglChooseConfig(eglDisplay, attribList, configs, 1, configCounts) || configCounts[0] < 1) return null;

        attribList = new int[]{EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL10.EGL_NONE};
        EGLContext eglContext = egl.eglCreateContext(eglDisplay, configs[0], EGL10.EGL_NO_CONTEXT, attribList);
        if (eglContext == null || eglContext == EGL10.EGL_NO_CONTEXT) return null;
        try {
            if (!egl.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, eglContext)) return null;
            GL10 gl = (GL10)eglContext.getGL();
            return new String[] {
                Objects.toString(gl.glGetString(GL10.GL_RENDERER), ""),
                Objects.toString(gl.glGetString(GL10.GL_VENDOR), ""),
                Objects.toString(gl.glGetString(GL10.GL_VERSION), "")
            };
        }
        finally {
            egl.eglMakeCurrent(eglDisplay, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_SURFACE, EGL10.EGL_NO_CONTEXT);
            egl.eglDestroyContext(eglDisplay, eglContext);
        }
    }

    public static String getRenderer(Context context) {
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String value = preferences.getString("gpu_renderer", "");
        if (!value.isEmpty()) return value;

        ArrayMap<String, String> gpuInfo = loadGPUInformation(context);
        return gpuInfo.get("renderer");
    }

    public static String getVendor(Context context) {
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String value = preferences.getString("gpu_vendor", "");
        if (!value.isEmpty()) return value;

        ArrayMap<String, String> gpuInfo = loadGPUInformation(context);
        return gpuInfo.get("vendor");
    }

    public static String getVersion(Context context) {
        final SharedPreferences preferences = PreferenceManager.getDefaultSharedPreferences(context);
        String value = preferences.getString("gpu_version", "");
        if (!value.isEmpty()) return value;

        ArrayMap<String, String> gpuInfo = loadGPUInformation(context);
        return gpuInfo.get("version");
    }

    /** False only when the renderer is known and is not an Adreno (e.g. Mali, Xclipse). */
    public static boolean mayBeAdreno(Context context) {
        String renderer = getRenderer(context);
        return renderer == null || renderer.isEmpty() || renderer.toLowerCase(Locale.ENGLISH).contains("adreno");
    }

    public static boolean isAdreno6xx(Context context) {
        return getRenderer(context).toLowerCase(Locale.ENGLISH).matches(".*adreno[^6]+6[0-9]{2}.*");
    }
}
