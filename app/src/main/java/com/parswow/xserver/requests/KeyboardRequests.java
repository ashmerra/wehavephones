package com.parswow.xserver.requests;

import static com.parswow.xserver.Keyboard.KEYSYMS_PER_KEYCODE;
import static com.parswow.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import com.parswow.xconnector.XInputStream;
import com.parswow.xconnector.XOutputStream;
import com.parswow.xconnector.XStreamLock;
import com.parswow.xserver.Keyboard;
import com.parswow.xserver.XClient;
import com.parswow.xserver.errors.BadValue;
import com.parswow.xserver.errors.XRequestError;

import java.io.IOException;

public abstract class KeyboardRequests {
    public static void getKeyboardMapping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int firstKeycode = inputStream.readUnsignedByte();
        int count = inputStream.readUnsignedByte();
        inputStream.skip(2);
        if (firstKeycode < Keyboard.MIN_KEYCODE || firstKeycode + count > Keyboard.MAX_KEYCODE + 1)
            throw new BadValue(firstKeycode);
        int symbolCount = count * KEYSYMS_PER_KEYCODE;

        try (XStreamLock lock = outputStream.lock()) {
            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte(KEYSYMS_PER_KEYCODE);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt(symbolCount);
            outputStream.writePad(24);

            int offset = (firstKeycode - Keyboard.MIN_KEYCODE) * KEYSYMS_PER_KEYCODE;
            for (int i = 0; i < symbolCount; i++)
                outputStream.writeInt(client.xServer.keyboard.keysyms[offset + i]);
        }
    }

    public static void getModifierMapping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        try (XStreamLock lock = outputStream.lock()) {
            outputStream.writeByte(RESPONSE_CODE_SUCCESS);
            outputStream.writeByte((byte)1);
            outputStream.writeShort(client.getSequenceNumber());
            outputStream.writeInt(2);
            outputStream.writePad(24);
            outputStream.writePad(8);
        }
    }
}
