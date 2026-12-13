package com.wehavephones.renderer;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.opengl.GLES20;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;
import android.util.Log;

import com.wehavephones.BuildConfig;
import com.wehavephones.R;
import com.wehavephones.XrActivity;
import com.wehavephones.math.Mathf;
import com.wehavephones.math.XForm;
import com.wehavephones.renderer.material.CursorMaterial;
import com.wehavephones.renderer.material.ShaderMaterial;
import com.wehavephones.renderer.material.WindowMaterial;
import com.wehavephones.widget.XServerView;
import com.wehavephones.xserver.Bitmask;
import com.wehavephones.xserver.Atom;
import com.wehavephones.xserver.Cursor;
import com.wehavephones.xserver.Drawable;
import com.wehavephones.xserver.Pointer;
import com.wehavephones.xserver.Property;
import com.wehavephones.xserver.Window;
import com.wehavephones.xserver.WindowAttributes;
import com.wehavephones.xserver.WindowManager;
import com.wehavephones.xserver.XLock;
import com.wehavephones.xserver.XServer;

import java.util.ArrayList;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

public class GLRenderer implements GLSurfaceView.Renderer, WindowManager.OnWindowModificationListener, Pointer.OnPointerMotionListener {
    public final XServerView xServerView;
    private final XServer xServer;
    public final VertexAttribute quadVertices = new VertexAttribute("position", 2);
    private final float[] tmpXForm1 = XForm.getInstance();
    private final float[] tmpXForm2 = XForm.getInstance();
    private final CursorMaterial cursorMaterial = new CursorMaterial();
    private final WindowMaterial windowMaterial = new WindowMaterial();
    public final ViewTransformation viewTransformation = new ViewTransformation();
    private final Drawable rootCursorDrawable;
    private final ArrayList<RenderableWindow> renderableWindows = new ArrayList<>();
    private String forceFullscreenWMClass = null;
    private boolean fullscreen = false;
    private boolean toggleFullscreen = false;
    public boolean viewportNeedsUpdate = true;
    private boolean cursorVisible = true;
    // Set by an overlay that drives the pointer itself, independent of the session's own visibility.
    private boolean cursorHidden = false;
    private boolean screenOffsetYRelativeToCursor = false;
    // Surface row where the soft keyboard begins, or -1 when that is unknown.
    private volatile int keyboardTop = -1;
    // Guest pixels the picture is currently moved up while the keyboard is shown.
    private float keyboardPan = 0;
    // A pointer row the pan ignores until the pointer moves off it.
    private float heldPointerY = Float.NaN;
    private String[] unviewableWMClasses = null;
    private float magnifierZoom = 1.0f;
    private boolean magnifierEnabled = true;
    public int surfaceWidth;
    public int surfaceHeight;
    private final EffectComposer effectComposer;
    private long completedMemoryTrims;
    // Optional callback invoked once per rendered frame (GL thread).
    private Runnable onFrameRendered;
    private volatile long minFrameIntervalMs;
    private long lastFrameUptimeMs;

    public GLRenderer(XServerView xServerView, XServer xServer) {
        this.xServerView = xServerView;
        this.xServer = xServer;
        this.effectComposer = new EffectComposer(this);
        rootCursorDrawable = createRootCursorDrawable();

        quadVertices.put(new float[]{
            0.0f, 0.0f,
            0.0f, 1.0f,
            1.0f, 0.0f,
            1.0f, 1.0f
        });

        xServer.windowManager.addOnWindowModificationListener(this);
        xServer.pointer.addOnPointerMotionListener(this);
    }

    @Override
    public void onSurfaceCreated(GL10 gl, EGLConfig config) {
        GPUImage.checkIsSupported();

        GLES20.glFrontFace(GLES20.GL_CCW);
        GLES20.glDisable(GLES20.GL_CULL_FACE);

        GLES20.glDisable(GLES20.GL_DEPTH_TEST);
        GLES20.glDepthMask(false);

        GLES20.glEnable(GLES20.GL_BLEND);
        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);
        GLES20.glClearColor(0.0f, 0.0f, 0.0f, 0.0f);
    }

    @Override
    public void onSurfaceChanged(GL10 gl, int width, int height) {
        if (XrActivity.isEnabled(null)) {
            XrActivity activity = XrActivity.getInstance();
            activity.init();
            width = activity.getWidth();
            height = activity.getHeight();
            GLES20.glViewport(0, 0, width, height);
            magnifierEnabled = false;
        }

        surfaceWidth = width;
        surfaceHeight = height;
        viewTransformation.update(width, height, xServer.screenInfo.width, xServer.screenInfo.height);
        viewportNeedsUpdate = true;
    }

    @Override
    public void onDrawFrame(GL10 gl) {
        long interval = minFrameIntervalMs;
        if (interval > 0) {
            // Requests coalesce while the GL thread waits, so this caps the host frame rate.
            long wait = lastFrameUptimeMs + interval - SystemClock.uptimeMillis();
            if (wait > 0) SystemClock.sleep(Math.min(wait, interval));
        }
        lastFrameUptimeMs = SystemClock.uptimeMillis();

        if (toggleFullscreen) {
            fullscreen = !fullscreen;
            toggleFullscreen = false;
            viewportNeedsUpdate = true;

        }

        drawFrame();

        Runnable cb = onFrameRendered;
        if (cb != null) cb.run();
    }

    public void drawFrame() {
        boolean xrFrame = false;
        boolean xrImmersive = false;
        if (XrActivity.isEnabled(null)) {
            xrImmersive = XrActivity.getImmersive();
            xrFrame = XrActivity.getInstance().beginFrame(xrImmersive, XrActivity.getSBS());
        }

        // Update the viewport if necessary
        if (viewportNeedsUpdate && magnifierEnabled) {
            if (fullscreen) {
                GLES20.glViewport(0, 0, surfaceWidth, surfaceHeight);
            }
            else {
                GLES20.glViewport(viewTransformation.viewOffsetX, viewTransformation.viewOffsetY, viewTransformation.viewWidth, viewTransformation.viewHeight);
            }
            viewportNeedsUpdate = false;
        }

        // Clear the screen before drawing
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT);

        // Apply basic transformations and draw windows
        if (magnifierEnabled) {
            // Apply magnifier transformations if enabled
            float pointerX = 0;
            float pointerY = 0;
            float magnifierZoom = !screenOffsetYRelativeToCursor ? this.magnifierZoom : 1.0f;

            if (magnifierZoom != 1.0f) {
                pointerX = Mathf.clamp(xServer.pointer.getX() * magnifierZoom - xServer.screenInfo.width * 0.5f, 0, xServer.screenInfo.width * Math.abs(1.0f - magnifierZoom));
            }

            if (screenOffsetYRelativeToCursor) {
                pointerY = keyboardPan();
            }
            else if (magnifierZoom != 1.0f) {
                float scaleY = Math.abs(1.0f - magnifierZoom);
                float offsetY = xServer.screenInfo.height * 0.5f;
                pointerY = Mathf.clamp(xServer.pointer.getY() * magnifierZoom - offsetY, 0, xServer.screenInfo.height * scaleY);
            }

            XForm.makeTransform(tmpXForm2, -pointerX, -pointerY, magnifierZoom, magnifierZoom, 0);
        } else {
            if (!fullscreen) {
                int pointerY = 0;
                if (screenOffsetYRelativeToCursor) {
                    short halfScreenHeight = (short)(xServer.screenInfo.height / 2);
                    pointerY = Mathf.clamp(xServer.pointer.getY() - halfScreenHeight / 2, 0, halfScreenHeight);
                }

                XForm.makeTransform(tmpXForm2, viewTransformation.sceneOffsetX, viewTransformation.sceneOffsetY - pointerY, viewTransformation.sceneScaleX, viewTransformation.sceneScaleY, 0);

                GLES20.glEnable(GLES20.GL_SCISSOR_TEST);
                GLES20.glScissor(viewTransformation.viewOffsetX, viewTransformation.viewOffsetY, viewTransformation.viewWidth, viewTransformation.viewHeight);
            } else {
                XForm.identity(tmpXForm2);
            }
        }

        renderWindows();

        // Render cursor if enabled
        if (cursorVisible && !cursorHidden) renderCursor();

        // Disable scissor test if magnifier is disabled and not in fullscreen mode
        if (!magnifierEnabled && !fullscreen) {
            GLES20.glDisable(GLES20.GL_SCISSOR_TEST);
        }

        // Apply all the effects using EffectComposer
        if (effectComposer.hasEffects()) {
            effectComposer.render();  // <-- This line applies the effects
        }

        // Finalize XR frame if supported
        if (xrFrame) {
            XrActivity.getInstance().endFrame();
            XrActivity.updateControllers();
            xServerView.requestRender();
        }
    }


    @Override
    public void onMapWindow(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onUnmapWindow(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onChangeWindowZOrder(Window window) {
        xServerView.queueEvent(this::updateScene);
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowContent(Window window) {
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowGeometry(final Window window, boolean resized) {
        if (resized) {
            xServerView.queueEvent(this::updateScene);
        }
        else xServerView.queueEvent(() -> updateWindowPosition(window));
        xServerView.requestRender();
    }

    @Override
    public void onUpdateWindowAttributes(Window window, Bitmask mask) {
        if (mask.isSet(WindowAttributes.FLAG_CURSOR)) xServerView.requestRender();
    }

    @Override
    public void onModifyWindowProperty(Window window, Property property) {
        refreshWindowStyle(property.name);
    }

    @Override
    public void onDeleteWindowProperty(Window window, int atom) {
        refreshWindowStyle(atom);
    }

    private void refreshWindowStyle(int atom) {
        if (atom == Atom.getId("_WINE_HWND_EXSTYLE")) {
            xServerView.queueEvent(this::updateScene);
            xServerView.requestRender();
        }
    }

    @Override
    public void onPointerMove(short x, short y) {
        xServerView.requestRender();
    }


    private void renderDrawable(Drawable drawable, int x, int y, ShaderMaterial material) {
        if (drawable == null) return;
        synchronized (drawable.renderLock) {
            Texture texture = drawable.getTexture();
            texture.updateFromDrawable(drawable);

            XForm.set(tmpXForm1, x, y, drawable.width, drawable.height);

            XForm.multiply(tmpXForm1, tmpXForm1, tmpXForm2);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
            GLES20.glUniform1i(material.getUniformLocation("texture"), 0);
            GLES20.glUniform1fv(material.getUniformLocation("xform"), tmpXForm1.length, tmpXForm1, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        }
    }

    private void renderWindows() {
        windowMaterial.use();
        GLES20.glUniform2f(windowMaterial.getUniformLocation("viewSize"), xServer.screenInfo.width, xServer.screenInfo.height);
        quadVertices.bind(windowMaterial.programId);
        // Wine's layered surfaces contain premultiplied BGRA pixels.
        GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA);

        try (XLock lock = xServer.lock(XServer.Lockable.DRAWABLE_MANAGER)) {
            // Wine can stack the game over an equally sized desktop. Keep both
            // in the scene so moving or unmapping the game reveals the desktop.
            int count = renderableWindows.size();
            for (int i = 0; i < count; i++) {
                RenderableWindow window = renderableWindows.get(i);
                if (i + 1 < count && renderableWindows.get(i + 1).hides(window)) continue;
                GLES20.glUniform1i(windowMaterial.getUniformLocation("useAlpha"), window.layered ? 1 : 0);
                renderDrawable(window.content, window.rootX, window.rootY, windowMaterial);
            }
        }

        GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA);

        quadVertices.disable();

        int error = GLES20.glGetError();
        if (error != GLES20.GL_NO_ERROR) {
            Log.e("GLRenderer", "OpenGL Error: " + error);
        }

    }

    private void renderCursor() {
        cursorMaterial.use();
        GLES20.glUniform2f(cursorMaterial.getUniformLocation("viewSize"), xServer.screenInfo.width, xServer.screenInfo.height);
        quadVertices.bind(cursorMaterial.programId);

        try (XLock lock = xServer.lock(XServer.Lockable.DRAWABLE_MANAGER)) {
            Window pointWindow = xServer.inputDeviceManager.getPointWindow();
            Cursor cursor = pointWindow != null ? pointWindow.attributes.getCursor() : null;
            short x = xServer.pointer.getClampedX();
            short y = xServer.pointer.getClampedY();

            if (cursor != null) {
                if (cursor.isVisible()) renderDrawable(cursor.cursorImage, x - cursor.hotSpotX, y - cursor.hotSpotY, cursorMaterial);
            }
            else renderDrawable(rootCursorDrawable, x, y, cursorMaterial);
        }

        quadVertices.disable();
    }

    public void toggleFullscreen() {
        toggleFullscreen = true;
        xServerView.requestRender();
    }

    // Compatibility API used by XServerDisplayActivity (host-side fullscreen forcing).
    public void setForceFullscreenWMClass(String wmClass) {
        this.forceFullscreenWMClass = wmClass;
    }

    /** Minimum time between two host frames; 0 draws every requested frame. */
    public void setMinFrameIntervalMs(long intervalMs) {
        minFrameIntervalMs = Math.max(0, intervalMs);
        xServerView.requestRender();
    }

    // Compatibility API used by FrameRating (host-side FPS overlay).
    public void setOnFrameRendered(Runnable onFrameRendered) {
        this.onFrameRendered = onFrameRendered;
    }

    private Drawable createRootCursorDrawable() {
        Context context = xServerView.getContext();
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inScaled = false;
        Bitmap bitmap = BitmapFactory.decodeResource(context.getResources(), R.drawable.cursor, options);
        return Drawable.fromBitmap(bitmap);
    }

    private void updateScene() {
        try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
            renderableWindows.clear();
            collectRenderableWindows(xServer.windowManager.rootWindow, xServer.windowManager.rootWindow.getX(), xServer.windowManager.rootWindow.getY());
        }
    }

    private void collectRenderableWindows(Window window, int x, int y) {
        if (!window.attributes.isMapped()) return;
        if (window != xServer.windowManager.rootWindow) {
            boolean viewable = true;

            if (forceFullscreenWMClass != null) {
                String wmClass = window.getClassName();
                // If a WM_CLASS is forced fullscreen, only render that window.
                if (wmClass == null || !wmClass.contains(forceFullscreenWMClass)) {
                    viewable = false;
                }
            }

            if (unviewableWMClasses != null) {
                String wmClass = window.getClassName();
                for (String unviewableWMClass : unviewableWMClasses) {
                    if (wmClass.contains(unviewableWMClass)) {
                        if (window.attributes.isEnabled()) window.disableAllDescendants();
                        viewable = false;
                        break;
                    }
                }
            }

            if (viewable)
                renderableWindows.add(new RenderableWindow(window.getContent(), x, y, window.isLayered()));
        }

        for (Window child : window.getChildren()) {
            collectRenderableWindows(child, child.getX() + x, child.getY() + y);
        }
    }

    private void removeRenderableWindow(Window window) {
        for (int i = 0; i < renderableWindows.size(); i++) {
            if (renderableWindows.get(i).content == window.getContent()) {
                renderableWindows.remove(i);
                break;
            }
        }
    }

    private void updateWindowPosition(Window window) {
        for (RenderableWindow renderableWindow : renderableWindows) {
            if (renderableWindow.content == window.getContent()) {
                renderableWindow.rootX = window.getRootX();
                renderableWindow.rootY = window.getRootY();
                break;
            }
        }
    }

    public void setCursorVisible(boolean cursorVisible) {
        this.cursorVisible = cursorVisible;
        xServerView.requestRender();
    }

    /** Hides the cursor without changing {@link #isCursorVisible()}, for touch modes that never point. */
    public void setCursorHidden(boolean cursorHidden) {
        if (this.cursorHidden == cursorHidden) return;
        this.cursorHidden = cursorHidden;
        xServerView.requestRender();
    }

    public boolean isCursorVisible() {
        return cursorVisible;
    }

    public boolean isScreenOffsetYRelativeToCursor() {
        return screenOffsetYRelativeToCursor;
    }

    /** Guest pixels the picture is moved up to keep the pointer above the soft keyboard. */
    public int getScreenOffsetY() {
        if (!screenOffsetYRelativeToCursor || !magnifierEnabled) return 0;
        return Math.round(keyboardPan());
    }

    /**
     * The picture holds still while the pointer stays in the part above the keyboard. It moves
     * up only as far as a lower pointer needs, never so far that empty space shows between the
     * picture and the keyboard, and drops back once the pointer goes above the shown part.
     * Without a known keyboard height the pointer is kept a quarter of the way down.
     */
    private synchronized float keyboardPan() {
        float height = xServer.screenInfo.height;
        int top = keyboardTop;
        int viewTop = fullscreen ? 0 : viewTransformation.viewOffsetY;
        int viewHeight = fullscreen ? surfaceHeight : viewTransformation.viewHeight;
        float pointerY = xServer.pointer.getY();
        if (pointerY == heldPointerY) return keyboardPan;
        heldPointerY = Float.NaN;
        if (top < 0 || viewHeight <= 0) return Mathf.clamp(pointerY - height * 0.25f, 0, height * 0.5f);
        float visible = Mathf.clamp((top - viewTop) * height / viewHeight, 0, height);
        // Room for the pointer image below its hot spot.
        float margin = height * 0.04f;
        float needed = pointerY + margin - visible;
        if (keyboardPan < needed || pointerY < keyboardPan) keyboardPan = needed;
        keyboardPan = Mathf.clamp(keyboardPan, 0, height - visible);
        return keyboardPan;
    }

    /** The surface row where the soft keyboard begins, or -1 when it is hidden or unknown. */
    public void setKeyboardTop(int keyboardTop) {
        if (this.keyboardTop == keyboardTop) return;
        this.keyboardTop = keyboardTop;
        xServerView.requestRender();
    }

    /**
     * Keep the game still for the pointer where it is now, until it moves. A tap that focused a
     * field the game then moved, such as chat raised below the toolbar, leaves the pointer
     * where the field used to be.
     */
    public void holdKeyboardPan() {
        synchronized (this) {
            heldPointerY = xServer.pointer.getY();
            keyboardPan = 0;
        }
        xServerView.requestRender();
    }

    public void setScreenOffsetYRelativeToCursor(boolean screenOffsetYRelativeToCursor) {
        synchronized (this) {
            keyboardPan = 0;
            if (!screenOffsetYRelativeToCursor) heldPointerY = Float.NaN;
        }
        this.screenOffsetYRelativeToCursor = screenOffsetYRelativeToCursor;
        xServerView.requestRender();
    }

    public boolean isFullscreen() {
        return fullscreen;
    }

    public float getMagnifierZoom() {
        return magnifierZoom;
    }

    public void setMagnifierZoom(float magnifierZoom) {
        this.magnifierZoom = magnifierZoom;
        xServerView.requestRender();
    }

    public int getSurfaceWidth() {
        return surfaceWidth;
    }

    public int getSurfaceHeight() {
        return surfaceHeight;
    }

    public boolean isViewportNeedsUpdate() {
        return viewportNeedsUpdate;
    }

    public void setViewportNeedsUpdate(boolean viewportNeedsUpdate) {
        this.viewportNeedsUpdate = viewportNeedsUpdate;
    }

    public VertexAttribute getQuadVertices() {
        return quadVertices;
    }

    public EffectComposer getEffectComposer (){
        return effectComposer;
    }

    private void renderWindowEffect(Drawable drawable, int x, int y, ShaderMaterial material) {
        // Implement the rendering effect logic here
        synchronized (drawable.renderLock) {
            Texture texture = drawable.getTexture();
            texture.updateFromDrawable(drawable);

            XForm.set(tmpXForm1, x, y, drawable.width, drawable.height);
            XForm.multiply(tmpXForm1, tmpXForm1, tmpXForm2);

            GLES20.glActiveTexture(GLES20.GL_TEXTURE0);
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture.getTextureId());
            if (GLES20.glIsTexture(texture.getTextureId()) == false) {
                Log.e("GLRenderer", "Invalid texture binding!");
            }

            GLES20.glUniform1i(material.getUniformLocation("texture"), 0);
            GLES20.glUniform1fv(material.getUniformLocation("xform"), tmpXForm1.length, tmpXForm1, 0);
            GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, quadVertices.count());
            GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, 0);
        }
    }

    public void setUnviewableWMClasses(String... unviewableWMNames) {
        this.unviewableWMClasses = unviewableWMNames;
    }

    /**
     * Release renderer caches that are cheap to recreate: the effect-composer
     * render targets and ordinary GL textures of unmapped windows. Hardware
     * images retain their shared backing because a drawable can still use it.
     * Runs on the GL thread. The next draw recreates ordinary textures through
     * {@link Texture#updateFromDrawable(Drawable)}.
     */
    public void trimMemory() {
        xServerView.queueEvent(() -> {
            long started = System.nanoTime();
            int[] textureCounts = new int[2];
            effectComposer.releaseBuffers();
            try (XLock lock = xServer.lock(XServer.Lockable.WINDOW_MANAGER, XServer.Lockable.DRAWABLE_MANAGER)) {
                releaseUnmappedTextures(xServer.windowManager.rootWindow, textureCounts);
            }
            completedMemoryTrims++;
            if (BuildConfig.DEBUG) Log.i("WeHavePhonesTrim", "completed=" + completedMemoryTrims
                    + " releasedTextures=" + textureCounts[0] + " retainedHardwareImages=" + textureCounts[1]
                    + " elapsedUs=" + (System.nanoTime() - started) / 1000);
            xServerView.requestRender();
        });
    }

    private void releaseUnmappedTextures(Window window, int[] counts) {
        if (window == null) return;
        if (!window.attributes.isMapped() && window.getContent() != null) {
            Texture texture = window.getContent().getTexture();
            if (texture instanceof GPUImage) {
                counts[1]++;
            } else if (texture != null && texture.isAllocated()) {
                texture.destroy();
                counts[0]++;
            }
        }
        for (Window child : window.getChildren()) releaseUnmappedTextures(child, counts);
    }
}
