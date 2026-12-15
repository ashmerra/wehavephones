package com.parswow.xenvironment.components;

import com.parswow.sysvshm.SysVSHMConnectionHandler;
import com.parswow.sysvshm.SysVSHMRequestHandler;
import com.parswow.sysvshm.SysVSharedMemory;
import com.parswow.xconnector.UnixSocketConfig;
import com.parswow.xconnector.XConnectorEpoll;
import com.parswow.xenvironment.EnvironmentComponent;
import com.parswow.xserver.SHMSegmentManager;
import com.parswow.xserver.XServer;

public class SysVSharedMemoryComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    public final UnixSocketConfig socketConfig;
    private SysVSharedMemory sysVSharedMemory;
    private final XServer xServer;

    public SysVSharedMemoryComponent(XServer xServer, UnixSocketConfig socketConfig) {
        this.xServer = xServer;
        this.socketConfig = socketConfig;
    }

    @Override
    public void start() {
        if (connector != null) return;
        sysVSharedMemory = new SysVSharedMemory();
        connector = new XConnectorEpoll(socketConfig, new SysVSHMConnectionHandler(sysVSharedMemory), new SysVSHMRequestHandler());
        connector.start();

        xServer.setSHMSegmentManager(new SHMSegmentManager(sysVSharedMemory));
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.stop();
            connector = null;
        }

        sysVSharedMemory.deleteAll();
    }
}
