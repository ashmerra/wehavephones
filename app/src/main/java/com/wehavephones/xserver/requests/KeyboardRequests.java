package com.wehavephones.xserver.requests;

import static com.wehavephones.xserver.Keyboard.KEYSYMS_PER_KEYCODE;
import static com.wehavephones.xserver.XClientRequestHandler.RESPONSE_CODE_SUCCESS;

import com.wehavephones.xconnector.XInputStream;
import com.wehavephones.xconnector.XOutputStream;
import com.wehavephones.xconnector.XStreamLock;
import com.wehavephones.xserver.Keyboard;
import com.wehavephones.xserver.XClient;
import com.wehavephones.xserver.errors.BadValue;
import com.wehavephones.xserver.errors.XRequestError;

import java.io.IOException;

public abstract class KeyboardRequests {
    public static void getKeyboardMapping(XClient client, XInputStream inputStream, XOutputStream outputStream) throws IOException, XRequestError {
        int firstKeycode = inputStream.readUnsignedByte();
        int count = inputStream.readUnsignedByte();
        if (client.xServer.startupTrace != null)
            client.traceStartup("GetKeyboardMapping first=" + firstKeycode + " count=" + count);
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
