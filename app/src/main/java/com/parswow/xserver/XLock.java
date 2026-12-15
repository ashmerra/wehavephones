package com.parswow.xserver;

public interface XLock extends AutoCloseable {
    @Override
    void close();
}
