package io.papermc.paper.entity;
public interface TeleportFlag {
  enum EntityState implements TeleportFlag { RETAIN_PASSENGERS, RETAIN_VEHICLE, RETAIN_OPEN_INVENTORY }
}
