package net.ryuya_dev.simejiclean;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.regex.Pattern;

final class LicenseParser {
  private static final Pattern HEADING = Pattern.compile("(?m)^===== ([^\\r\\n]+) =====\\r?\\n\\r?\\n");

  record Component(String id, String title, String version, String license, String notice, String body) {}

  private LicenseParser() {}

  static List<Component> parse(String catalog, String notices) {
    // 区切りとして付加された改行だけを外し、原文の改行と空白は残す。
    var matcher = HEADING.matcher(notices);
    if (!matcher.find()) throw new IllegalArgumentException("Missing license sections");
    String header = notices.substring(0, matcher.start());
    var sections = new LinkedHashMap<String, String>();
    do {
      String file = matcher.group(1);
      int start = matcher.end();
      boolean next = matcher.find();
      int end = next ? matcher.start() - 1 : notices.length();
      if (end > start && next && notices.charAt(end - 1) == '\r') end--;
      if (end <= start || sections.put(file, notices.substring(start, end)) != null) {
        throw new IllegalArgumentException(file);
      }
      if (!next) break;
    } while (true);

    var result = new ArrayList<Component>();
    String attribution = null;
    for (String row : catalog.split("\\r?\\n")) {
      if (row.trim().isEmpty() || row.startsWith("#")) continue;
      String[] fields = row.split("\t", -1);
      String[] coordinate = fields[0].split(":");
      if (fields.length != 4 || coordinate.length != 3) throw new IllegalArgumentException(row);
      String body = sections.get(fields[2]);
      if (body == null) throw new IllegalArgumentException(fields[2]);
      int offset = header.indexOf(fields[0]);
      if (offset < 0) throw new IllegalArgumentException(fields[0]);
      if (attribution == null) attribution = header.substring(0, offset);
      String notice = attribution + fields[0] + "\n" + fields[1] + "\n" + fields[3];
      result.add(new Component(fields[0], coordinate[1], coordinate[2], fields[1], notice, body));
    }
    if (result.isEmpty()) throw new IllegalArgumentException("Empty license catalog");
    return result;
  }
}
