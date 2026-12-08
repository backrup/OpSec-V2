package backrup.opsecv2.protection;

public interface OpsecFromPacketAccess {
    void opsec$setFromPacket();
    default void opsec$setSilent() {}
}
