package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.require;
import static cn.edu.curriculum.Model.*;

import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Consumer;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVPrinter;
import org.apache.commons.csv.CSVRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CsvService {

  public static final String[] COURSE_HEADERS = {
    "id",
    "planId",
    "code",
    "name",
    "credits",
    "semester",
    "period",
    "selectionGroup",
    "module",
    "included",
    "creditSemester",
    "source",
    "sourcePage",
    "note",
  };
  public static final String[] EDGE_HEADERS = { "id", "planId", "fromId", "toId", "fromName", "toName", "source", "sourcePage", "note", "enabled" };
  private final CatalogService catalog;
  private final Store store;

  public CsvService(CatalogService catalog, Store store) {
    this.catalog = catalog;
    this.store = store;
  }

  @Transactional(rollbackFor = Exception.class)
  public int importCourses(String plan, InputStream file, boolean replace) throws IOException {
    catalog.plan(plan);
    if (replace) store.clearPlanCourses(plan);
    var ids = store.courseIds();
    return readRows(
      plan,
      file,
      r -> {
        String term = nullable(r, "creditSemester");
        var c = new Course(
          value(r, "id", Store.id("C")),
          plan,
          value(r, "code", ""),
          value(r, "name", ""),
          new BigDecimal(value(r, "credits", "")),
          value(r, "semester", ""),
          value(r, "period", "UNKNOWN"),
          value(r, "selectionGroup", "REQUIRED"),
          value(r, "module", ""),
          bool(r, "included", true),
          term == null ? null : Integer.valueOf(term),
          value(r, "source", "用户CSV导入"),
          Integer.parseInt(value(r, "sourcePage", "0")),
          value(r, "note", "")
        );
        CatalogService.validateCourseFields(c);
        require(ids.add(c.id()), "课程记录编号重复：" + c.id());
        store.insertCourse(c);
      },
      "name",
      "credits",
      "semester",
      "period",
      "selectionGroup"
    );
  }

  @Transactional(rollbackFor = Exception.class)
  public int importPrerequisites(String plan, InputStream file) throws IOException {
    catalog.plan(plan);
    var ids = store.edgeIds();
    var courses = store.courseIds(plan);
    return readRows(
      plan,
      file,
      r -> {
        var edge = new Prerequisite(
          value(r, "id", Store.id("P")),
          plan,
          nullable(r, "fromId"),
          nullable(r, "toId"),
          value(r, "fromName", ""),
          value(r, "toName", ""),
          value(r, "source", "用户CSV导入"),
          Integer.parseInt(value(r, "sourcePage", "0")),
          value(r, "note", ""),
          bool(r, "enabled", true)
        );
        CatalogService.validatePrerequisiteFields(edge);
        require(ids.add(edge.id()), "关系编号重复；导入用于追加，修改已有关系请使用编辑功能");
        require(edge.fromId() == null || courses.contains(edge.fromId()), "先修课程必须属于当前方案");
        require(edge.toId() == null || courses.contains(edge.toId()), "后续课程必须属于当前方案");
        store.insertEdge(edge);
      },
      "fromName",
      "toName"
    );
  }

  private int readRows(String plan, InputStream file, Consumer<CSVRecord> save, String... columns) throws IOException {
    try (var rows = parser(file)) {
      requireHeaders(rows, columns);
      int count = 0;
      for (var row : rows) {
        try {
          require(row.isConsistent(), "列数与表头不一致，请保留空值对应的逗号");
          requirePlan(row, plan);
          save.accept(row);
          count++;
        } catch (IllegalArgumentException e) {
          throw new IllegalArgumentException("第" + (row.getRecordNumber() + 1) + "行：" + e.getMessage(), e);
        }
      }
      require(count > 0, "CSV中没有记录");
      return count;
    }
  }

  public byte[] exportCourses(String planId, boolean template) throws IOException {
    StringWriter out = new StringWriter();
    out.write('\ufeff');
    try (CSVPrinter printer = new CSVPrinter(out, CSVFormat.DEFAULT.builder().setHeader(COURSE_HEADERS).get())) {
      if (template) printer.printRecord("", planId, "", "示例课程", "2", "3", "FIRST", "REQUIRED", "基础课程", true, "", "人工录入", 0, "");
      else for (Course c : store.slice(planId, null).courses())
        printer.printRecord(
          c.id(),
          c.planId(),
          cell(c.code()),
          cell(c.name()),
          c.credits(),
          c.semester(),
          c.period(),
          c.selectionGroup(),
          cell(c.module()),
          c.included(),
          c.creditSemester(),
          cell(c.source()),
          c.sourcePage(),
          cell(c.note())
        );
    }
    return out.toString().getBytes(StandardCharsets.UTF_8);
  }

  public byte[] exportPrerequisites(String planId, boolean template) throws IOException {
    StringWriter out = new StringWriter();
    out.write('\ufeff');
    try (CSVPrinter p = new CSVPrinter(out, CSVFormat.DEFAULT.builder().setHeader(EDGE_HEADERS).get())) {
      if (template) p.printRecord("", planId, "", "", "先修课程原文", "后续课程原文", "人工录入", 0, "编号留空表示暂未绑定", true);
      else for (Prerequisite e : store.slice(planId, null).prerequisites())
        p.printRecord(
          e.id(),
          e.planId(),
          e.fromId(),
          e.toId(),
          cell(e.fromName()),
          cell(e.toName()),
          cell(e.source()),
          e.sourcePage(),
          cell(e.note()),
          e.enabled()
        );
    }
    return out.toString().getBytes(StandardCharsets.UTF_8);
  }

  private static CSVParser parser(InputStream input) throws IOException {
    PushbackReader reader = new PushbackReader(
      new InputStreamReader(
        input,
        StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
      ),
      1
    );
    int first = reader.read();
    if (first != -1 && first != 0xfeff) reader.unread(first);
    return CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true).setIgnoreEmptyLines(true).setTrim(true).get().parse(reader);
  }

  private static void requireHeaders(CSVParser parser, String... headers) {
    CatalogService.require(new HashSet<>(parser.getHeaderNames()).size() == parser.getHeaderNames().size(), "CSV表头不能重复");
    for (String h : headers) CatalogService.require(parser.getHeaderMap().containsKey(h), "缺少CSV表头：" + h);
  }

  private static String value(CSVRecord r, String key, String fallback) {
    return r.isMapped(key) && r.isSet(key) && !r.get(key).isBlank() ? r.get(key) : fallback;
  }

  private static String nullable(CSVRecord r, String key) {
    String s = value(r, key, "");
    return s.isEmpty() ? null : s;
  }

  private static boolean bool(CSVRecord r, String key, boolean fallback) {
    String s = value(r, key, String.valueOf(fallback));
    CatalogService.require(s.equalsIgnoreCase("true") || s.equalsIgnoreCase("false"), key + "须为true或false");
    return Boolean.parseBoolean(s);
  }

  private static void requirePlan(CSVRecord r, String planId) {
    CatalogService.require(value(r, "planId", planId).equals(planId), "CSV中的planId与当前方案不一致");
  }

  // 文本导出避免表格软件将用户输入解释成公式。
  private static String cell(String s) {
    return s.matches("^[=+@\\-].*") ? "'" + s : s;
  }
}
