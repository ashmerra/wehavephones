package com.parswow.xserver.extensions;

import com.parswow.xconnector.XInputStream;
import com.parswow.xconnector.XOutputStream;
import com.parswow.xserver.XClient;
import com.parswow.xserver.errors.XRequestError;

import java.io.IOException;

public interface Extension {
    String getName();

    byte getMajorOpcode();

    byte getFirstErrorId();

    byte getFirstEventId();

    void handleRequest(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError;
}
