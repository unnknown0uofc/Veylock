package org.bukkit;
import java.net.URI;
import java.util.List;
import net.kyori.adventure.text.Component;
public interface ServerLinks {
  ServerLink addLink(Type type, URI url);
  ServerLink addLink(Component displayName, URI url);
  boolean removeLink(ServerLink link);
  List<ServerLink> getLinks();
  interface ServerLink { }
  enum Type { REPORT_BUG, COMMUNITY_GUIDELINES, SUPPORT, STATUS, FEEDBACK, COMMUNITY, WEBSITE, FORUMS, NEWS, ANNOUNCEMENTS }
}
