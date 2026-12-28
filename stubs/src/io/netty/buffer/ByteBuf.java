package io.netty.buffer;
public abstract class ByteBuf {
  public abstract int readableBytes();
  public abstract int readerIndex();
  public abstract byte getByte(int index);
  public abstract ByteBuf getBytes(int index, byte[] dst);
}
