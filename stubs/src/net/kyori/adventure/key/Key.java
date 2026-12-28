package net.kyori.adventure.key;
public interface Key extends Comparable<Key> {
  static Key key(String namespace, String value) { throw null; }
  String namespace();
  String value();
  String asString();
}
