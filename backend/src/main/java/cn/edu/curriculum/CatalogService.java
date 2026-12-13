package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Order(1)
public class CatalogService implements ApplicationRunner {

  private record CollegeReview(List<Plan> plans, List<Course> courses, List<Prerequisite> prerequisites, Set<String> newCorrespondenceIds) {}

  private final Store store;
  private final ObjectMapper mapper;
  private final boolean seed;

  public CatalogService(Store store, ObjectMapper mapper, @Value("${app.seed:true}") boolean seed) {
    this.store = store;
    this.mapper = mapper;
    this.seed = seed;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    if (!seed) return;
    try (var stream = new ClassPathResource("seed/workspace.json").getInputStream()) {
      Workspace w = mapper.readValue(stream, Workspace.class);
      if (store.plans().isEmpty()) {
        w.plans().forEach(store::insertPlan);
        w.courses().forEach(store::insertCourse);
        w.prerequisites().forEach(store::savePrerequisite);
      } else {
        // 补正首版跨页漏入的面向对象课程；仅匹配完整原始数据集，不覆盖用户自建/替换数据。
        var existing = store
          .courses()
          .stream()
          .filter(c -> c.planId().equals("2022") || c.planId().equals("2026"))
          .toList();
        var missing = w
          .courses()
          .stream()
          .filter(c -> c.id().equals("2026-C083"))
          .findFirst();
        var names = existing.stream().collect(Collectors.toMap(Course::id, Course::name));
        if (
          missing.isPresent() &&
          names.size() == 161 &&
          w
            .courses()
            .stream()
            .allMatch(c -> c.id().equals("2026-C083") || c.name().equals(names.get(c.id())))
        ) store.insertCourse(missing.get());
      }
    }
    CollegeReview baseline;
    try (var stream = new ClassPathResource("seed/college-review-baseline.json").getInputStream()) {
      baseline = mapper.readValue(stream, CollegeReview.class);
    }
    for (String resource : List.of("seed/electronic-information.json", "seed/automation-college.json")) {
      try (var stream = new ClassPathResource(resource).getInputStream()) {
        Workspace addition = mapper.readValue(stream, Workspace.class);
        installAdditionalPlans(addition);
        applyCollegeReview(addition, baseline);
      }
    }
  }

  private void installAdditionalPlans(Workspace addition) {
    var existingIds = store.plans().stream().map(Plan::id).collect(Collectors.toSet());
    var missingPlans = addition
      .plans()
      .stream()
      .filter(plan -> !existingIds.contains(plan.id()))
      .toList();
    if (missingPlans.isEmpty()) return;
    var newIds = missingPlans.stream().map(Plan::id).collect(Collectors.toSet());
    missingPlans.forEach(store::insertPlan);
    addition
      .courses()
      .stream()
      .filter(c -> newIds.contains(c.planId()))
      .forEach(store::insertCourse);
    addition
      .prerequisites()
      .stream()
      .filter(p -> newIds.contains(p.planId()))
      .forEach(store::savePrerequisite);
    addition
      .correspondences()
      .stream()
      .filter(c -> newIds.contains(c.oldPlanId()) && newIds.contains(c.newPlanId()))
      .forEach(store::saveCorrespondence);
  }

  private void applyCollegeReview(Workspace reviewed, CollegeReview baseline) {
    var earlierPlans = baseline.plans().stream().collect(Collectors.toMap(Plan::id, Function.identity()));
    for (Plan plan : reviewed.plans()) {
      Plan earlier = earlierPlans.get(plan.id());
      if (earlier != null) store.updatePlanRule(plan.id(), earlier.directionRule(), plan.directionRule());
    }

    var earlierCourses = baseline.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    var currentCourses = store.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    for (Course course : reviewed.courses()) {
      Course earlier = earlierCourses.get(course.id());
      Course current = currentCourses.get(course.id());
      if (earlier != null && current != null && sameCourse(current, earlier)) {
        store.updateCourse(course);
        currentCourses.put(course.id(), course);
      }
    }

    var earlierEdges = baseline.prerequisites().stream().collect(Collectors.toMap(Prerequisite::id, Function.identity()));
    var currentEdges = store.prerequisites().stream().collect(Collectors.toMap(Prerequisite::id, Function.identity()));
    for (Prerequisite edge : reviewed.prerequisites()) {
      if (earlierEdges.containsKey(edge.id()) && earlierEdges.get(edge.id()).equals(currentEdges.get(edge.id()))) {
        store.savePrerequisite(edge);
      }
    }

    var sourceCourses = reviewed.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    var mappings = store.mappings();
    var groups = store.correspondences();
    for (Correspondence group : reviewed.correspondences()) {
      if (!baseline.newCorrespondenceIds().contains(group.id())) continue;
      if (
        groups
          .stream()
          .anyMatch(
            existing ->
              existing.id().equals(group.id()) ||
              (samePair(existing.oldPlanId(), existing.newPlanId(), group) &&
                (!Collections.disjoint(existing.oldCourseIds(), group.oldCourseIds()) ||
                  !Collections.disjoint(existing.newCourseIds(), group.newCourseIds())))
          )
      ) continue;
      if (
        mappings
          .stream()
          .anyMatch(
            existing ->
              samePair(existing.oldPlanId(), existing.newPlanId(), group) &&
              ((existing.oldCourseId() != null && group.oldCourseIds().contains(existing.oldCourseId())) ||
                (existing.newCourseId() != null && group.newCourseIds().contains(existing.newCourseId())))
          )
      ) continue;
      if (
        group
          .oldCourseIds()
          .stream()
          .allMatch(id -> unchangedCourse(id, currentCourses, sourceCourses)) &&
        group
          .newCourseIds()
          .stream()
          .allMatch(id -> unchangedCourse(id, currentCourses, sourceCourses))
      ) {
        store.saveCorrespondence(group);
      }
    }
  }

  private static boolean samePair(String oldId, String newId, Correspondence group) {
    return group.oldPlanId().equals(oldId) && group.newPlanId().equals(newId);
  }

  private static boolean unchangedCourse(String id, Map<String, Course> current, Map<String, Course> source) {
    return current.containsKey(id) && sameCourse(current.get(id), source.get(id));
  }

  static boolean sameCourse(Course a, Course b) {
    return (
      a.id().equals(b.id()) &&
      a.planId().equals(b.planId()) &&
      a.code().equals(b.code()) &&
      a.name().equals(b.name()) &&
      a.credits().compareTo(b.credits()) == 0 &&
      a.semester().equals(b.semester()) &&
      a.period().equals(b.period()) &&
      a.selectionGroup().equals(b.selectionGroup()) &&
      a.module().equals(b.module()) &&
      a.included() == b.included() &&
      Objects.equals(a.creditSemester(), b.creditSemester()) &&
      a.source().equals(b.source()) &&
      a.sourcePage() == b.sourcePage() &&
      a.note().equals(b.note())
    );
  }

  public Plan plan(String id) {
    return store
      .plans()
      .stream()
      .filter(p -> p.id().equals(id))
      .findFirst()
      .orElseThrow(() -> new IllegalArgumentException("培养方案不存在：" + id));
  }

  public Course course(String id) {
    return java.util.Optional.ofNullable(store.findCourse(id)).orElseThrow(() -> new IllegalArgumentException("课程不存在：" + id));
  }

  public void validate(Course c) {
    plan(c.planId());
    validateCourseFields(c);
  }

  static void validateCourseFields(Course c) {
    require(c.id() != null && c.id().matches("[A-Za-z0-9_-]{1,64}"), "课程编号须为1—64位字母、数字、下划线或连字符");
    require(c.name() != null && !c.name().isBlank() && c.name().length() <= 200, "课程名称不能为空且不能超过200字");
    require(
      c.credits() != null &&
        c.credits().signum() >= 0 &&
        c.credits().compareTo(new java.math.BigDecimal("100")) <= 0 &&
        c.credits().stripTrailingZeros().scale() <= 2,
      "学分须为0—100，最多两位小数"
    );
    require(
      c.semester() != null && (c.semester().isBlank() || c.semester().matches("[1-8]([-—–][1-8])?(/[1-8]([-—–][1-8])?)*")),
      "学期填写1—8、7-8、1/2等；未知留空"
    );
    require(c.semester().isBlank() || !AnalysisService.semesters(c.semester()).isEmpty(), "学期区间须从小到大填写");
    require(c.period() != null && Set.of("FIRST", "SECOND", "FULL", "UNKNOWN").contains(c.period()), "行课时间段须为FIRST、SECOND、FULL或UNKNOWN");
    require(c.selectionGroup() != null && c.selectionGroup().matches("[A-Z_0-9]{1,80}"), "修读分组须为大写英文、数字或下划线");
    require(c.creditSemester() == null || (c.creditSemester() >= 1 && c.creditSemester() <= 8), "学分归属学期须为1—8");
    require(
      c.creditSemester() == null ||
        AnalysisService.semesters(c.semester()).isEmpty() ||
        AnalysisService.semesters(c.semester()).contains(c.creditSemester()),
      "学分归属学期须在课程执行学期范围内"
    );
    require(
      c.code() != null &&
        c.code().length() <= 80 &&
        c.module() != null &&
        c.module().length() <= 200 &&
        c.note() != null &&
        c.note().length() <= 2000 &&
        c.source() != null &&
        c.source().length() <= 300 &&
        c.sourcePage() >= 0,
      "课程代码、模块、来源或备注格式不正确"
    );
  }

  @Transactional
  public Course saveCourse(Course c, boolean update) {
    validate(c);
    if (update) {
      require(course(c.id()).planId().equals(c.planId()), "不能把课程移动到另一个方案");
      store.updateCourse(c);
    } else {
      require(store.findCourse(c.id()) == null, "课程记录编号重复：" + c.id());
      store.insertCourse(c);
    }
    return c;
  }

  @Transactional
  public Prerequisite savePrerequisite(Prerequisite p) {
    plan(p.planId());
    validatePrerequisiteFields(p);
    var existing = store
      .prerequisites()
      .stream()
      .filter(x -> x.id().equals(p.id()))
      .findFirst();
    require(existing.isEmpty() || existing.get().planId().equals(p.planId()), "关系编号已被其他方案使用");
    if (p.fromId() != null) require(course(p.fromId()).planId().equals(p.planId()), "先修课程必须属于当前方案");
    if (p.toId() != null) require(course(p.toId()).planId().equals(p.planId()), "后续课程必须属于当前方案");
    store.savePrerequisite(p);
    return p;
  }

  static void validatePrerequisiteFields(Prerequisite p) {
    require(p.id() != null && p.id().matches("[A-Za-z0-9_-]{1,64}"), "关系编号格式不正确");
    require(
      p.fromName() != null &&
        !p.fromName().isBlank() &&
        p.fromName().length() <= 200 &&
        p.toName() != null &&
        !p.toName().isBlank() &&
        p.toName().length() <= 200,
      "请保留先修项和后续课程的原文名称"
    );
    require(
      p.source() != null && p.source().length() <= 300 && p.sourcePage() >= 0 && p.note() != null && p.note().length() <= 2000,
      "关系来源或备注格式不正确"
    );
  }

  @Transactional
  public Mapping confirm(Mapping m) {
    require(!m.oldPlanId().equals(m.newPlanId()), "请选择两个不同版本");
    require(plan(m.oldPlanId()).major().equals(plan(m.newPlanId()).major()), "只比较同一专业的两个版本");
    require(m.oldCourseId() != null || m.newCourseId() != null, "至少选择一门课程");
    if (m.oldCourseId() != null) require(course(m.oldCourseId()).planId().equals(m.oldPlanId()), "旧版课程不属于旧版方案");
    if (m.newCourseId() != null) require(course(m.newCourseId()).planId().equals(m.newPlanId()), "新版课程不属于新版方案");
    require(m.note() != null && m.note().length() <= 2000, "备注最多2000字");
    for (Correspondence group : store.correspondences())
      if (!group.status().equals("REJECTED") && group.oldPlanId().equals(m.oldPlanId()) && group.newPlanId().equals(m.newPlanId())) require(
        (m.oldCourseId() == null || !group.oldCourseIds().contains(m.oldCourseId())) &&
          (m.newCourseId() == null || !group.newCourseIds().contains(m.newCourseId())),
        "课程已在有效对应组中，请先停用原对应组"
      );
    for (Mapping x : store.mappings())
      if (x.oldPlanId().equals(m.oldPlanId()) && x.newPlanId().equals(m.newPlanId())) {
        require(
          !(m.oldCourseId() != null && m.oldCourseId().equals(x.oldCourseId())) &&
            !(m.newCourseId() != null && m.newCourseId().equals(x.newCourseId())),
          "该课程已经确认过对应关系，请先撤销原关系"
        );
      }
    Mapping saved = new Mapping(Store.id("M"), m.oldPlanId(), m.newPlanId(), m.oldCourseId(), m.newCourseId(), m.note());
    store.insertMapping(saved);
    return saved;
  }

  public static void require(boolean condition, String message) {
    if (!condition) throw new IllegalArgumentException(message);
  }
}
