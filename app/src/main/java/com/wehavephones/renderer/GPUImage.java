package com.wehavephones.renderer;

import androidx.annotation.Keep;
import com.wehavephones.xserver.Drawable;
import java.nio.ByteBuffer;

public class GPUImage extends Texture {
    private long hardwareBufferPtr;
    private long imageKHRPtr;
    private ByteBuffer virtualData;
    private short stride;
    private static boolean supported = false;
    private static volatile boolean lockPerCopy = false;

    static {
        System.loadLibrary("wehavephones");
    }

    public GPUImage(short width, short height) {
        hardwareBufferPtr = createHardwareBuffer(width, height);
        if (hardwareBufferPtr != 0) {
            virtualData = lockHardwareBuffer(hardwareBufferPtr);
            if (virtualData == null) {
                System.err.println("Error: Failed to lock hardware buffer");
                destroyHardwareBuffer(hardwareBufferPtr, false);
                hardwareBufferPtr = 0;
            }
        } else {
            System.err.println("Error: Failed to create hardware buffer");
        }
    }
    
    /**
     * PowerVR only. Its buffers are not CPU coherent, so a buffer locked once and read for
     * good showed stale lines. DRI3 buffers then stay unlocked and every copy out of them
     * takes a fresh read lock (copyAreaToBuffer). Other GPUs keep the single lock.
     */
    public static void setLockPerCopy(boolean enabled) {
        lockPerCopy = enabled;
    }

    public GPUImage(int socketFd) {
        hardwareBufferPtr = hardwareBufferFromSocket(socketFd);
        if (hardwareBufferPtr != 0 && lockPerCopy) {
            stride = getHardwareBufferStride(hardwareBufferPtr);
        } else if (hardwareBufferPtr != 0) {
            virtualData = lockHardwareBuffer(hardwareBufferPtr);
            if (virtualData == null) {
                System.err.println("Error: Failed to lock hardware buffer");
                destroyHardwareBuffer(hardwareBufferPtr, false);
                hardwareBufferPtr = 0;
            }
        } else {
            System.err.println("Error: Failed to create hardware buffer");
        }
    }

    /** True for a DRI3 buffer read with a fresh lock per copy (see setLockPerCopy). */
    public boolean readsPerCopy() {
        return hardwareBufferPtr != 0 && virtualData == null;
    }

    public void copyAreaToBuffer(short srcX, short srcY, short dstX, short dstY, short width, short height, short dstStride, ByteBuffer dstData) {
        if (hardwareBufferPtr != 0 && dstData != null) {
            nativeCopyAreaToBuffer(hardwareBufferPtr, srcX, srcY, dstX, dstY, width, height, dstStride, dstData);
        }
    }

    @Override
    public void allocateTexture(short width, short height, ByteBuffer data) {
        if (isAllocated()) return;
        super.allocateTexture(width, height, null);
        if (hardwareBufferPtr != 0) {
            imageKHRPtr = createImageKHR(hardwareBufferPtr, textureId);
            if (imageKHRPtr == 0) {
                System.err.println("Error: Failed to create EGL image");
                destroyHardwareBuffer(hardwareBufferPtr, virtualData != null);
                hardwareBufferPtr = 0;
            }
        }
    }

    @Override
    public void updateFromDrawable(Drawable drawable) {
        if (!isAllocated()) allocateTexture(drawable.width, drawable.height, null);
        needsUpdate = false;
    }

    public short getStride() {
        return stride;
    }

    @Keep
    private void setStride(short stride) {
        this.stride = stride;
    }

    public ByteBuffer getVirtualData() {
        return virtualData;
    }

    @Override
    public void destroy() {
        if (imageKHRPtr != 0) {
            destroyImageKHR(imageKHRPtr);
            imageKHRPtr = 0;
        }
        if (hardwareBufferPtr != 0) {
            destroyHardwareBuffer(hardwareBufferPtr, virtualData != null);
            hardwareBufferPtr = 0;
        }
        virtualData = null;
        super.destroy();
    }

    public static boolean isSupported() {
        return supported;
    }

    public static void checkIsSupported() {
        final short size = 8;
        GPUImage gpuImage = new GPUImage(size, size);
        gpuImage.allocateTexture(size, size, null);
        supported = gpuImage.hardwareBufferPtr != 0 && gpuImage.imageKHRPtr != 0 && gpuImage.virtualData != null;
        gpuImage.destroy();
    }

    private native long hardwareBufferFromSocket(int fd);
    
    private native long createHardwareBuffer(short width, short height);

    private native void destroyHardwareBuffer(long hardwareBufferPtr, boolean isLocked);

    private native short getHardwareBufferStride(long hardwareBufferPtr);

    private native void nativeCopyAreaToBuffer(long hardwareBufferPtr, short srcX, short srcY, short dstX, short dstY, short width, short height, short dstStride, ByteBuffer dstData);

    private native ByteBuffer lockHardwareBuffer(long hardwareBufferPtr);

    private native long createImageKHR(long hardwareBufferPtr, int textureId);

    private native void destroyImageKHR(long imageKHRPtr);
}
