package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HexFormat;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class Store {

  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;

  public Store(JdbcTemplate jdbc, ObjectMapper mapper) {
    this.jdbc = jdbc;
    this.mapper = mapper;
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Workspace workspace() {
    return new Workspace(plans(), courses(), prerequisites(), mappings(), correspondences());
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Workspace slice(String plan, String other) {
    String where = " WHERE plan_id IN (?,?) ORDER BY plan_id,id";
    return new Workspace(
      other == null ? plans().stream().filter(p -> p.id().equals(plan)).toList() : plans(),
      jdbc.query("SELECT * FROM course" + where, this::course, plan, other),
      jdbc.query("SELECT * FROM prerequisite" + where, this::edge, plan, other),
      other == null
        ? List.of()
        : jdbc.query("SELECT * FROM course_mapping WHERE old_plan_id=? AND new_plan_id=? ORDER BY id", this::mapping, plan, other),
      other == null
        ? List.of()
        : jdbc.query("SELECT payload FROM course_correspondence WHERE old_plan_id=? AND new_plan_id=? ORDER BY id", this::group, plan, other)
    );
  }

  // A single-plan slice has stable order and only the plan, courses and relationships used by the trial.
  String planVersion(Workspace slice) {
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256").digest(mapper.writeValueAsBytes(slice));
      return HexFormat.of().formatHex(digest, 0, 8);
    } catch (JsonProcessingException | NoSuchAlgorithmException e) {
      throw new IllegalStateException("无法生成方案数据标记", e);
    }
  }

  Course findCourse(String id) {
    return jdbc.query("SELECT * FROM course WHERE id=?", this::course, id).stream().findFirst().orElse(null);
  }

  private Correspondence group(ResultSet row, int n) throws SQLException {
    try {
      return mapper.readValue(row.getString(1), Correspondence.class);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("课程对应记录无法读取", e);
    }
  }

  public List<Correspondence> correspondences() {
    return jdbc.query("SELECT payload FROM course_correspondence ORDER BY id", this::group);
  }

  @Transactional
  public void saveCorrespondence(Correspondence c) {
    var previous = jdbc.queryForList("SELECT payload FROM course_correspondence WHERE id=?", String.class, c.id());
    try {
      String payload = mapper.writeValueAsString(c);
      if (previous.isEmpty()) jdbc.update("INSERT INTO course_correspondence VALUES (?,?,?,?)", c.id(), c.oldPlanId(), c.newPlanId(), payload);
      else jdbc.update("UPDATE course_correspondence SET payload=? WHERE id=?", payload, c.id());
      jdbc.update(
        "INSERT INTO correspondence_audit VALUES (?,?,?,?,?,?)",
        id("A"),
        c.id(),
        previous.isEmpty() ? "INFER" : c.status(),
        previous.isEmpty() ? "" : previous.get(0),
        payload,
        java.time.LocalDateTime.now().toString()
      );
    } catch (JsonProcessingException e) {
      throw new IllegalArgumentException("对应记录格式不正确", e);
    }
  }

  public List<java.util.Map<String, Object>> correspondenceHistory(String id) {
    return jdbc.queryForList(
      "SELECT action,previous_payload,next_payload,changed_at FROM correspondence_audit WHERE correspondence_id=? ORDER BY changed_at,id",
      id
    );
  }

  public List<Plan> plans() {
    return jdbc.query("SELECT * FROM curriculum_plan ORDER BY id", (r, n) ->
      new Plan(
        r.getString("id"),
        r.getString("name"),
        r.getString("major"),
        r.getString("version_label"),
        r.getString("source"),
        r.getBigDecimal("graduation_credits"),
        r.getString("direction_rule")
      )
    );
  }

  public List<Course> courses() {
    return jdbc.query("SELECT * FROM course ORDER BY plan_id,id", this::course);
  }

  private Prerequisite edge(ResultSet r, int n) throws SQLException {
    return new Prerequisite(
      r.getString("id"),
      r.getString("plan_id"),
      r.getString("from_id"),
      r.getString("to_id"),
      r.getString("from_name"),
      r.getString("to_name"),
      r.getString("source"),
      r.getInt("source_page"),
      r.getString("note"),
      r.getBoolean("enabled")
    );
  }

  public List<Prerequisite> prerequisites() {
    return jdbc.query("SELECT * FROM prerequisite ORDER BY plan_id,id", this::edge);
  }

  private Mapping mapping(ResultSet r, int n) throws SQLException {
    return new Mapping(
      r.getString("id"),
      r.getString("old_plan_id"),
      r.getString("new_plan_id"),
      r.getString("old_course_id"),
      r.getString("new_course_id"),
      r.getString("note")
    );
  }

  public List<Mapping> mappings() {
    return jdbc.query("SELECT * FROM course_mapping ORDER BY id", this::mapping);
  }

  public void insertPlan(Plan p) {
    jdbc.update(
      "INSERT INTO curriculum_plan VALUES (?,?,?,?,?,?,?)",
      p.id(),
      p.name(),
      p.major(),
      p.versionLabel(),
      p.source(),
      p.graduationCredits(),
      p.directionRule()
    );
  }

  public void updatePlanRule(String id, String earlier, String reviewed) {
    jdbc.update("UPDATE curriculum_plan SET direction_rule=? WHERE id=? AND direction_rule=?", reviewed, id, earlier);
  }

  public void insertCourse(Course c) {
    jdbc.update(
      "INSERT INTO course (id,plan_id,code,name,credits,semester,period,selection_group,module,included,credit_semester,source,source_page,note) VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?,?)",
      c.id(),
      c.planId(),
      c.code(),
      c.name(),
      c.credits(),
      c.semester(),
      c.period(),
      c.selectionGroup(),
      c.module(),
      c.included(),
      c.creditSemester(),
      c.source(),
      c.sourcePage(),
      c.note()
    );
  }

  public void updateCourse(Course c) {
    jdbc.update(
      "UPDATE course SET code=?,name=?,credits=?,semester=?,period=?,selection_group=?,module=?,included=?,credit_semester=?,source=?,source_page=?,note=? WHERE id=? AND plan_id=?",
      c.code(),
      c.name(),
      c.credits(),
      c.semester(),
      c.period(),
      c.selectionGroup(),
      c.module(),
      c.included(),
      c.creditSemester(),
      c.source(),
      c.sourcePage(),
      c.note(),
      c.id(),
      c.planId()
    );
  }

  java.util.Set<String> courseIds() {
    return new java.util.HashSet<>(jdbc.queryForList("SELECT id FROM course", String.class));
  }

  java.util.Set<String> edgeIds() {
    return new java.util.HashSet<>(jdbc.queryForList("SELECT id FROM prerequisite", String.class));
  }

  java.util.Set<String> courseIds(String plan) {
    return new java.util.HashSet<>(jdbc.queryForList("SELECT id FROM course WHERE plan_id=?", String.class, plan));
  }

  public void savePrerequisite(Prerequisite p) {
    jdbc.update("DELETE FROM prerequisite WHERE id=?", p.id());
    insertEdge(p);
  }

  void insertEdge(Prerequisite p) {
    jdbc.update(
      "INSERT INTO prerequisite (id,plan_id,from_id,to_id,from_name,to_name,source,source_page,note,enabled) VALUES (?,?,?,?,?,?,?,?,?,?)",
      p.id(),
      p.planId(),
      p.fromId(),
      p.toId(),
      p.fromName(),
      p.toName(),
      p.source(),
      p.sourcePage(),
      p.note(),
      p.enabled()
    );
  }

  public void insertMapping(Mapping m) {
    jdbc.update("INSERT INTO course_mapping VALUES (?,?,?,?,?,?)", m.id(), m.oldPlanId(), m.newPlanId(), m.oldCourseId(), m.newCourseId(), m.note());
  }

  public void deleteMapping(String id) {
    jdbc.update("DELETE FROM course_mapping WHERE id=?", id);
  }

  public void deletePrerequisite(String id) {
    jdbc.update("DELETE FROM prerequisite WHERE id=?", id);
  }

  java.util.Set<String> initializedPlans() {
    return new java.util.HashSet<>(jdbc.queryForList("SELECT plan_id FROM plan_seed_state", String.class));
  }

  void markInitialized(String id, String origin) {
    jdbc.update("INSERT INTO plan_seed_state (plan_id, origin) VALUES (?,?)", id, origin);
  }

  public void clearPlanCourses(String id) {
    // The replacement flag commits or rolls back together with the imported rows.
    jdbc.update("DELETE FROM plan_seed_state WHERE plan_id=?", id);
    markInitialized(id, "REPLACED");
    jdbc.update("DELETE FROM course_correspondence WHERE old_plan_id=? OR new_plan_id=?", id, id);
    jdbc.update("DELETE FROM course_mapping WHERE old_plan_id=? OR new_plan_id=?", id, id);
    jdbc.update("DELETE FROM prerequisite WHERE plan_id=?", id);
    jdbc.update("DELETE FROM schedule_scenario WHERE plan_id=?", id);
    jdbc.update("DELETE FROM course WHERE plan_id=?", id);
  }

  public static String id(String prefix) {
    return prefix + UUID.randomUUID().toString().replace("-", "");
  }

  private Course course(ResultSet r, int n) throws SQLException {
    int sem = r.getInt("credit_semester");
    Integer creditSemester = r.wasNull() ? null : sem;
    return new Course(
      r.getString("id"),
      r.getString("plan_id"),
      r.getString("code"),
      r.getString("name"),
      r.getBigDecimal("credits"),
      r.getString("semester"),
      r.getString("period"),
      r.getString("selection_group"),
      r.getString("module"),
      r.getBoolean("included"),
      creditSemester,
      r.getString("source"),
      r.getInt("source_page"),
      r.getString("note")
    );
  }
}
