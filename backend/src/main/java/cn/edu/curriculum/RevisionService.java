package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.*;
import static cn.edu.curriculum.Model.*;
import static cn.edu.curriculum.Revision.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class RevisionService {

  private final Store store;
  private final RevisionAnalysis analysis;
  private final JdbcTemplate jdbc;
  private final ObjectMapper mapper;
  private final TimetableService timetable;

  public RevisionService(Store store, RevisionAnalysis analysis, JdbcTemplate jdbc, ObjectMapper mapper, TimetableService timetable) {
    this.store = store;
    this.analysis = analysis;
    this.jdbc = jdbc;
    this.mapper = mapper;
    this.timetable = timetable;
  }

  public List<Entry> list() {
    return jdbc.query(
      """
      SELECT id,name,created_at,finalized_at,edit_version
      FROM curriculum_revision ORDER BY created_at DESC,id DESC
      """,
      (row, index) -> new Entry(row.getString(1), row.getString(2), row.getString(3), row.getString(4), row.getInt(5))
    );
  }

  @Transactional(isolation = Isolation.REPEATABLE_READ)
  public Detail create(Create request) {
    require((request.planId() == null) != (request.parentId() == null), "请选择一个原版或已定版方案");
    Baseline baseline;
    if (request.parentId() != null) {
      Stored parent = load(request.parentId());
      require(parent.entry().finalizedAt() != null, "只能从已定版方案创建下一轮修订");
      baseline = new Baseline(parent.entry().name(), parent.entry().id(), parent.baseline().plan(), parent.draft(),
        parent.review().afterCredits(), null);
    } else {
      String planId = request.planId();
      var source = store.slice(planId, null);
      Plan plan = source
        .plans()
        .stream()
        .filter(p -> p.id().equals(planId))
        .findFirst()
        .orElseThrow(() -> new IllegalArgumentException("培养方案不存在"));
      baseline = original(plan, source, null);
    }
    return insert(request.name(), baseline, baseline.data());
  }

  @Transactional(isolation = Isolation.REPEATABLE_READ)
  public Detail fromTrial(FromTrial input) {
    var request = input.request();
    require(request != null && request.planId() != null, "请提供试调设置");
    require(input.planVersion() != null && !input.planVersion().isBlank(), "请先预览试调结果");
    var source = store.slice(request.planId(), null);
    require(!source.courses().isEmpty(), "原方案暂无课程，请先核对方案版本");
    if (!store.planVersion(source).equals(input.planVersion())) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "原方案已更新，请刷新数据并重新核对试调后再创建草稿");
    }
    var trial = new Trial(source, request, timetable);
    var allocations = request.semesterOverrides();
    require(trial.times.keySet().containsAll(allocations.keySet()) && allocations.values().stream().noneMatch(java.util.Objects::isNull),
      "学分归属必须引用本版课程且指定学期");
    var baseline = original(source.plans().get(0), source, new TrialSource(input.planVersion(), allocations));
    var courses = trial.times.values().stream().map(c -> {
      Integer term = allocations.get(c.id());
      return term == null || trial.moves.containsKey(c.id()) ? c : c.withTiming(c.semester(), c.period(), term);
    }).toList();
    var draft = new Draft(courses, source.prerequisites(), request.selectedIds(), request.allowSameSemesterHalves());
    validate(request.planId(), draft);
    return insert(input.name(), baseline, draft);
  }

  private static Baseline original(Plan plan, Workspace source, TrialSource trial) {
    var data = new Draft(source.courses(), source.prerequisites(), List.of(), true);
    return new Baseline(plan.name(), null, plan, data, null, trial);
  }

  private Detail insert(String name, Baseline baseline, Draft draft) {
    require(name != null && !name.isBlank() && name.trim().length() <= 200, "请输入不超过200字的修订方案名称");
    Entry entry = new Entry(Store.id("R"), name.trim(), Instant.now().toString(), null, 1);
    Review review = analysis.review(baseline, draft);
    jdbc.update(
      """
      INSERT INTO curriculum_revision (id,name,created_at,edit_version,base_payload,draft_payload)
      VALUES (?,?,?,?,?,?)
      """,
      entry.id(),
      entry.name(),
      entry.createdAt(),
      entry.editVersion(),
      encode(baseline),
      encode(draft)
    );
    return new Detail(entry, baseline, draft, review);
  }

  public Detail detail(String id) {
    Stored saved = load(id);
    Review review = saved.review() == null ? analysis.review(saved.baseline(), saved.draft()) : saved.review();
    return new Detail(saved.entry(), saved.baseline(), saved.draft(), review);
  }

  public Detail save(String id, Save input) {
    Stored saved = requireEditable(id, input.editVersion());
    Draft draft = input.draft();
    validate(saved.baseline().plan().id(), draft);
    Review review = analysis.review(saved.baseline(), draft);
    Entry entry = saved.entry();
    checkUpdated(
      jdbc.update(
        """
        UPDATE curriculum_revision SET draft_payload=?, edit_version=edit_version+1
        WHERE id=? AND edit_version=? AND finalized_at IS NULL
        """,
        encode(draft),
        id,
        input.editVersion()
      )
    );
    return new Detail(new Entry(id, entry.name(), entry.createdAt(), null, entry.editVersion() + 1), saved.baseline(), draft, review);
  }

  public Detail finalizeRevision(String id, Finalize input) {
    Stored saved = requireEditable(id, input.editVersion());
    require(!saved.draft().courses().isEmpty(), "方案至少需要一门课程才能定版");
    Review review = analysis.review(saved.baseline(), saved.draft());
    require(review.blockers().isEmpty(), "请先处理草稿中的明确先修冲突和失效引用");
    require(review.warnings().isEmpty() || input.acknowledged(), "请确认已复核待核实项和学分提示");
    String finalizedAt = Instant.now().toString();
    checkUpdated(
      jdbc.update(
        """
        UPDATE curriculum_revision SET finalized_at=?, review_payload=?, edit_version=edit_version+1
        WHERE id=? AND edit_version=? AND finalized_at IS NULL
        """,
        finalizedAt,
        encode(review),
        id,
        input.editVersion()
      )
    );
    Entry entry = saved.entry();
    return new Detail(new Entry(id, entry.name(), entry.createdAt(), finalizedAt, entry.editVersion() + 1), saved.baseline(), saved.draft(), review);
  }

  private static void validate(String planId, Draft draft) {
    require(
      draft != null && draft.courses() != null && draft.prerequisites() != null && draft.selectedIds() != null,
      "请提供课程、先修关系和修读选择"
    );
    Set<String> courses = new HashSet<>();
    for (Course course : draft.courses()) {
      require(course != null && planId.equals(course.planId()), "草稿课程必须属于原方案的专业版本");
      validateCourseFields(course);
      require(courses.add(course.id()), "草稿课程编号重复：" + course.id());
    }
    Set<String> edges = new HashSet<>();
    for (Prerequisite edge : draft.prerequisites()) {
      require(edge != null && planId.equals(edge.planId()), "草稿先修项必须属于原方案的专业版本");
      validatePrerequisiteFields(edge);
      require(edges.add(edge.id()), "草稿先修项编号重复：" + edge.id());
    }
    require(courses.containsAll(draft.selectedIds()), "修读选择引用了草稿中不存在的课程");
  }

  private Stored requireEditable(String id, int version) {
    Stored saved = load(id);
    if (saved.entry().finalizedAt() != null) {
      throw new ResponseStatusException(HttpStatus.CONFLICT, "方案已定版。如需继续调整，请创建下一轮草稿");
    }
    checkUpdated(saved.entry().editVersion() == version ? 1 : 0);
    return saved;
  }

  private static void checkUpdated(int rows) {
    if (rows != 1) throw new ResponseStatusException(HttpStatus.CONFLICT, "草稿已被更新，请重新打开后再编辑");
  }

  private Stored load(String id) {
    Stored saved = jdbc
      .query(
        """
        SELECT name,created_at,finalized_at,edit_version,base_payload,draft_payload,review_payload
        FROM curriculum_revision WHERE id=?
        """,
        (row, index) ->
          new Stored(
            new Entry(id, row.getString(1), row.getString(2), row.getString(3), row.getInt(4)),
            decode(row.getString(5), Baseline.class),
            decode(row.getString(6), Draft.class),
            decode(row.getString(7), Review.class)
          ),
        id
      )
      .stream()
      .findFirst()
      .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "修订方案不存在"));
    // Older child snapshots do not embed their parent's frozen credit summary.
    var base = saved.baseline();
    if (base.parentId() == null || base.parentCredits() != null) return saved;
    var parent = jdbc.query("SELECT review_payload FROM curriculum_revision WHERE id=? AND finalized_at IS NOT NULL",
      (row, index) -> decode(row.getString(1), Review.class), base.parentId());
    if (parent.isEmpty()) return saved;
    var enriched = new Baseline(base.label(), base.parentId(), base.plan(), base.data(), parent.get(0).afterCredits(), base.trial());
    return new Stored(saved.entry(), enriched, saved.draft(), saved.review());
  }

  private String encode(Object value) {
    try {
      return mapper.writeValueAsString(value);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("无法保存修订方案", e);
    }
  }

  private <T> T decode(String value, Class<T> type) {
    if (value == null) return null;
    try {
      return mapper.readValue(value, type);
    } catch (JsonProcessingException e) {
      throw new IllegalStateException("无法读取修订方案", e);
    }
  }

  private record Stored(Entry entry, Baseline baseline, Draft draft, Review review) {}
}
