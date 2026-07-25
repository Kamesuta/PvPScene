package com.kamesuta.pvpscene.highlight.replay;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.Method;
import org.junit.jupiter.api.Test;

class CameraReplayHookTest {
    @Test
    void choosesBooleanOverloadAndNeverTheNetworkMarkerOverload() {
        Method method = CameraReplayHook.selectSendServerPacketMethod(
                ProtocolManagerLike.class, new FakePlayer(), new FakePacket());

        assertNotNull(method);
        assertArrayEquals(new Class<?>[] { FakePlayer.class, FakePacket.class, boolean.class },
                method.getParameterTypes());
        Object[] arguments = CameraReplayHook.sendServerPacketArguments(method, new FakePlayer(), new FakePacket());
        assertEquals(3, arguments.length);
        assertInstanceOf(FakePlayer.class, arguments[0]);
        assertInstanceOf(FakePacket.class, arguments[1]);
        assertEquals(Boolean.FALSE, arguments[2]);
    }

    @Test
    void fallsBackToTwoArgumentOverloadWhenBooleanOverloadIsUnavailable() {
        FakePlayer player = new FakePlayer();
        FakePacket packet = new FakePacket();
        Method method = CameraReplayHook.selectSendServerPacketMethod(TwoArgumentOnly.class, player, packet);

        assertNotNull(method);
        assertEquals(2, method.getParameterCount());
        assertArrayEquals(new Object[] { player, packet }, CameraReplayHook.sendServerPacketArguments(method, player, packet));
    }

    @Test
    void rejectsMethodsWhosePlayerOrPacketTypesDoNotMatch() {
        assertNull(CameraReplayHook.selectSendServerPacketMethod(WrongTypes.class, new FakePlayer(), new FakePacket()));
    }

    static final class FakePlayer { }
    static final class FakePacket { }
    static final class FakeNetworkMarker { }

    static final class ProtocolManagerLike {
        public void sendServerPacket(FakePlayer player, FakePacket packet, FakeNetworkMarker marker, boolean filters) { }
        public void sendServerPacket(FakePlayer player, FakePacket packet, boolean filters) { }
        public void sendServerPacket(FakePlayer player, FakePacket packet) { }
    }

    static final class TwoArgumentOnly {
        public void sendServerPacket(FakePlayer player, FakePacket packet) { }
    }

    static final class WrongTypes {
        public void sendServerPacket(String player, String packet, boolean filters) { }
    }
}
