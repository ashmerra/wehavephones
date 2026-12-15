package com.parswow.xenvironment.components;

import com.parswow.alsaserver.ALSAClient;
import com.parswow.alsaserver.ALSAClientConnectionHandler;
import com.parswow.alsaserver.ALSARequestHandler;
import com.parswow.xconnector.UnixSocketConfig;
import com.parswow.xconnector.XConnectorEpoll;
import com.parswow.xenvironment.EnvironmentComponent;

public class ALSAServerComponent extends EnvironmentComponent {
    private XConnectorEpoll connector;
    private final UnixSocketConfig socketConfig;

    public ALSAServerComponent(UnixSocketConfig socketConfig) {
        this.socketConfig = socketConfig;
    }

    @Override
    public void start() {
        if (connector != null) return;
        connector = new XConnectorEpoll(socketConfig, new ALSAClientConnectionHandler(), new ALSARequestHandler());
        connector.setMultithreadedClients(true);
        connector.start();
    }

    @Override
    public void stop() {
        if (connector != null) {
            connector.stop();
            connector = null;
        }
    }
}
