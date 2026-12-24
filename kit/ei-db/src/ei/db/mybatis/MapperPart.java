package ei.db.mybatis;

import ei.db.ai.AiSql;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.List;

/** AI 답에 든 매퍼 XML 조각(&lt;select&gt; 하나 · 여럿)을 매퍼 하나처럼 다룬다. IntelliJ 클래스를 쓰지 않는다. */
public final class MapperPart {
  private MapperPart() {}

  /** 조각이면 매퍼로 감싼다. mapper(보고 있는 매퍼의 글)가 있으면 namespace 와, 조각에 없는 &lt;sql&gt; 을 거기서 가져온다. */
  public static String whole(String code, @Nullable CharSequence mapper) {
    if (MapperDoc.isMapperText(code)) return code;
    MapperDoc open = mapper == null ? null : MapperDoc.parse(mapper);
    StringBuilder out = new StringBuilder("<mapper namespace=\"").append(open == null || open.namespace == null ? "" : open.namespace).append("\">\n").append(code).append('\n');
    if (open != null) {
      MapperDoc own = MapperDoc.parse(out + "</mapper>");
      for (MapperDoc.Node s : open.fragments.values()) if (own.fragment(s.attr("id")) == null) out.append(mapper, s.start, s.end).append('\n');
    }
    return out.append("</mapper>").toString();
  }

  /** 데이터를 바꾸지도 잠그지도 않는 &lt;select&gt; 들. */
  public static List<MapperDoc.Node> selects(MapperDoc doc) {
    List<MapperDoc.Node> out = new ArrayList<>();
    for (MapperDoc.Node s : doc.statements) if ("select".equals(s.name) && AiSql.isRead(doc.plainText(s))) out.add(s);
    return out;
  }
}
