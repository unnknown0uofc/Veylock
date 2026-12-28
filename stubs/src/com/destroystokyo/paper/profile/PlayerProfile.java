package com.destroystokyo.paper.profile;
import java.util.Collection;
import java.util.Set;
public interface PlayerProfile {
  Set<ProfileProperty> getProperties();
  void setProperties(Collection<ProfileProperty> properties);
  java.util.UUID getId();
}
