package apincer.music.server.jupnp;

import org.jupnp.transport.impl.NetworkAddressFactoryImpl;

import java.net.InetAddress;
import java.net.NetworkInterface;

import apincer.music.core.utils.NetworkUtils;

public class MediaServerAddressFactory extends NetworkAddressFactoryImpl {
    public MediaServerAddressFactory(int streamListenPort, int multicastResponsePort) {
        super(streamListenPort, multicastResponsePort);
    }

    @Override
    protected boolean isUsableAddress(NetworkInterface networkInterface, InetAddress address) {
        return super.isUsableAddress(networkInterface, address) && NetworkUtils.isServerInterface(networkInterface);
    }
}
