package com.velocitypowered.api.permission;
public enum Tristate {
  TRUE(true), FALSE(false), UNDEFINED(false);
  Tristate(boolean value) { }
  public boolean asBoolean() { throw null; }
}
