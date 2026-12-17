package io.netty.util;
public abstract class AbstractConstant<T extends AbstractConstant<T>> implements Constant<T> {
  public final int compareTo(T o) { throw null; }
}
