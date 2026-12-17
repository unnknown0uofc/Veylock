package com.velocitypowered.api.event.connection;
import com.velocitypowered.api.event.ResultedEvent;
import com.velocitypowered.api.proxy.messages.ChannelIdentifier;
import com.velocitypowered.api.proxy.messages.ChannelMessageSink;
import com.velocitypowered.api.proxy.messages.ChannelMessageSource;
public final class PluginMessageEvent implements ResultedEvent<PluginMessageEvent.ForwardResult> {
  public ForwardResult getResult() { throw null; }
  public void setResult(ForwardResult result) { throw null; }
  public ChannelMessageSource getSource() { throw null; }
  public ChannelMessageSink getTarget() { throw null; }
  public ChannelIdentifier getIdentifier() { throw null; }
  public byte[] getData() { throw null; }
  public static final class ForwardResult implements ResultedEvent.Result {
    public boolean isAllowed() { throw null; }
    public static ForwardResult forward() { throw null; }
    public static ForwardResult handled() { throw null; }
  }
}
