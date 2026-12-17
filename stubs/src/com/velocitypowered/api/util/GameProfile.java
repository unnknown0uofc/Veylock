package com.velocitypowered.api.util;
import java.util.List;
import java.util.UUID;
public final class GameProfile {
  public GameProfile(UUID id, String name, List<Property> properties) { throw null; }
  public UUID getId() { throw null; }
  public String getName() { throw null; }
  public List<Property> getProperties() { throw null; }
  public GameProfile withId(UUID id) { throw null; }
  public GameProfile withName(String name) { throw null; }
  public static final class Property {
    public Property(String name, String value, String signature) { throw null; }
    public String getName() { throw null; }
    public String getValue() { throw null; }
    public String getSignature() { throw null; }
  }
}
