package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.require;
import static cn.edu.curriculum.CatalogService.sameCourse;
import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.*;
import org.springframework.core.annotation.Order;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Order(2)
public class CorrespondenceService implements ApplicationRunner {

  private final Store store;
  private final CatalogService catalog;
  private final ObjectMapper mapper;
  private final boolean seed;

  public CorrespondenceService(Store s, CatalogService c, ObjectMapper m, @Value("${app.seed:true}") boolean seed) {
    store = s;
    catalog = c;
    mapper = m;
    this.seed = seed;
  }

  @Override
  @Transactional
  public void run(ApplicationArguments args) throws Exception {
    if (seed) reviewCanonicalData();
    if (
      seed &&
      store
        .correspondences()
        .stream()
        .noneMatch(c -> c.oldPlanId().equals("2022") && c.newPlanId().equals("2026")) &&
      store
        .plans()
        .stream()
        .anyMatch(p -> p.id().equals("2022")) &&
      store
        .plans()
        .stream()
        .anyMatch(p -> p.id().equals("2026"))
    ) infer("2022", "2026");
  }

  @Transactional
  public void reviewCanonicalData() throws java.io.IOException {
    com.fasterxml.jackson.databind.JsonNode baseline;
    try (var in = new ClassPathResource("seed/review-baseline-20261103.json").getInputStream()) {
      baseline = mapper.readTree(in);
    }
    Workspace source;
    List<Correspondence> reviewed;
    try (var in = new ClassPathResource("seed/workspace.json").getInputStream()) {
      source = mapper.readValue(in, Workspace.class);
    }
    try (var in = new ClassPathResource("seed/inferred-correspondences.json").getInputStream()) {
      reviewed = Arrays.asList(mapper.readValue(in, Correspondence[].class));
    }
    Map<String, Course> currentCourses = store
      .courses()
      .stream()
      .collect(Collectors.toMap(Course::id, c -> c));
    for (Course old : mapper.convertValue(baseline.get("courses"), Course[].class)) {
      Course current = currentCourses.get(old.id()),
        replacement = source
          .courses()
          .stream()
          .filter(c -> c.id().equals(old.id()))
          .findFirst()
          .orElse(null);
      if (current != null && replacement != null && sameCourse(current, old) && !sameCourse(current, replacement)) catalog.saveCourse(
        replacement,
        true
      );
    }
    Map<String, Correspondence> previous = Arrays.stream(mapper.convertValue(baseline.get("correspondences"), Correspondence[].class)).collect(
      Collectors.toMap(Correspondence::id, c -> c)
    );
    Map<String, Correspondence> replacements = reviewed.stream().collect(Collectors.toMap(Correspondence::id, c -> c));
    // 只替换与首版默认值完全相同的记录；用户确认、撤销或修改过的内容均保留。
    for (Correspondence current : store.correspondences())
      if (current.equals(previous.get(current.id())) && replacements.containsKey(current.id())) store.saveCorrespondence(
        replacements.get(current.id())
      );
  }

  @Transactional
  public int infer(String oldPlan, String newPlan) throws java.io.IOException {
    require(!oldPlan.equals(newPlan), "请选择两个不同版本");
    require(catalog.plan(oldPlan).major().equals(catalog.plan(newPlan).major()), "必须为同一专业");
    Workspace w = store.workspace();
    Set<String> used = new HashSet<>();
    w.mappings()
      .stream()
      .filter(m -> m.oldPlanId().equals(oldPlan) && m.newPlanId().equals(newPlan))
      .forEach(m -> {
        if (m.oldCourseId() != null) used.add(m.oldCourseId());
        if (m.newCourseId() != null) used.add(m.newCourseId());
      });
    // 已撤销的推断不因再次推断被悄悄恢复；人工新建仍可使用其课程。
    w.correspondences()
      .stream()
      .filter(c -> c.oldPlanId().equals(oldPlan) && c.newPlanId().equals(newPlan))
      .forEach(c -> {
        used.addAll(c.oldCourseIds());
        used.addAll(c.newCourseIds());
      });
    List<Correspondence> templates;
    Workspace source;
    try (var in = new ClassPathResource("seed/inferred-correspondences.json").getInputStream()) {
      templates = Arrays.asList(mapper.readValue(in, Correspondence[].class));
    }
    try (var in = new ClassPathResource("seed/workspace.json").getInputStream()) {
      source = mapper.readValue(in, Workspace.class);
    }
    Map<String, Course> reference = source
      .courses()
      .stream()
      .collect(Collectors.toMap(Course::id, c -> c));
    Map<String, Course> actual = w
      .courses()
      .stream()
      .collect(Collectors.toMap(Course::id, c -> c));
    int count = 0;
    if (oldPlan.equals("2022") && newPlan.equals("2026")) for (Correspondence c : templates) {
      List<String> ids = new ArrayList<>(c.oldCourseIds());
      ids.addAll(c.newCourseIds());
      if (
        ids.stream().noneMatch(used::contains) &&
        ids.stream().allMatch(id -> actual.containsKey(id) && reference.containsKey(id) && actual.get(id).name().equals(reference.get(id).name()))
      ) {
        store.saveCorrespondence(c);
        used.addAll(ids);
        count++;
      }
    }
    // 用户后续导入的记录只依据唯一同名做对应；不复用针对原始材料的合并结论。
    List<Course> old = w
      .courses()
      .stream()
      .filter(c -> c.planId().equals(oldPlan) && !used.contains(c.id()))
      .toList();
    List<Course> next = w
      .courses()
      .stream()
      .filter(c -> c.planId().equals(newPlan) && !used.contains(c.id()))
      .toList();
    for (var match : AnalysisService.match(old, next)) {
      if (!match.confidence().equals("HIGH")) continue;
      store.saveCorrespondence(
        new Correspondence(
          Store.id("I"),
          oldPlan,
          newPlan,
          "EQUIVALENT",
          List.of(match.oldCourseId()),
          List.of(match.newCourseId()),
          "INFERRED",
          "HIGH",
          "两版课程名称唯一一致，按同名课程对应；代码、学分和开课安排另行比较。",
          ""
        )
      );
      count++;
    }
    return count;
  }

  @Transactional
  public Correspondence save(Correspondence c) {
    require(c.id() != null && c.id().matches("[A-Za-z0-9_-]{1,64}"), "对应编号格式不正确");
    require(
      !c.oldPlanId().equals(c.newPlanId()) && catalog.plan(c.oldPlanId()).major().equals(catalog.plan(c.newPlanId()).major()),
      "请选择同一专业的两个不同版本"
    );
    require(c.oldCourseIds() != null && c.newCourseIds() != null, "请提供两侧课程列表");
    require(Set.of("EQUIVALENT", "RENAME", "MERGE", "SPLIT", "RESTRUCTURED", "ADDED", "REMOVED").contains(c.type()), "对应类型不正确");
    int a = c.oldCourseIds().size(),
      b = c.newCourseIds().size();
    require(
      switch (c.type()) {
        case "ADDED" -> a == 0 && b >= 1;
        case "REMOVED" -> a >= 1 && b == 0;
        case "MERGE" -> a >= 2 && b == 1;
        case "SPLIT" -> a == 1 && b >= 2;
        case "RESTRUCTURED" -> a >= 1 && b >= 1;
        default -> a == 1 && b == 1;
      },
      "课程数量与对应类型不符"
    );
    require(Set.of("INFERRED", "REVIEWED", "CONFIRMED", "REJECTED").contains(c.status()), "状态不正确");
    require(Set.of("HIGH", "MEDIUM", "LOW").contains(c.confidence()), "置信等级不正确");
    require(
      c.evidence() != null && !c.evidence().isBlank() && c.evidence().length() <= 12000 && c.note() != null && c.note().length() <= 3000,
      "请填写证据说明（最多12000字），备注最多3000字"
    );
    require(new HashSet<>(c.oldCourseIds()).size() == a && new HashSet<>(c.newCourseIds()).size() == b, "同一课程不能重复加入一个对应组");
    for (String id : c.oldCourseIds()) require(catalog.course(id).planId().equals(c.oldPlanId()), "旧版课程不属于旧版方案");
    for (String id : c.newCourseIds()) require(catalog.course(id).planId().equals(c.newPlanId()), "新版课程不属于新版方案");
    var previous = store
      .correspondences()
      .stream()
      .filter(x -> x.id().equals(c.id()))
      .findFirst();
    require(
      previous.isEmpty() || (previous.get().oldPlanId().equals(c.oldPlanId()) && previous.get().newPlanId().equals(c.newPlanId())),
      "不可移动对应记录到其他版本对"
    );
    if (!c.status().equals("REJECTED")) for (Mapping m : store.mappings())
      if (m.oldPlanId().equals(c.oldPlanId()) && m.newPlanId().equals(c.newPlanId())) require(
        (m.oldCourseId() == null || !c.oldCourseIds().contains(m.oldCourseId())) &&
          (m.newCourseId() == null || !c.newCourseIds().contains(m.newCourseId())),
        "课程已有单门人工对应，请先撤销该对应再使用分组对应"
      );
    if (!c.status().equals("REJECTED")) for (Correspondence x : store.correspondences())
      if (
        !x.id().equals(c.id()) && !x.status().equals("REJECTED") && x.oldPlanId().equals(c.oldPlanId()) && x.newPlanId().equals(c.newPlanId())
      ) require(
        Collections.disjoint(c.oldCourseIds(), x.oldCourseIds()) && Collections.disjoint(c.newCourseIds(), x.newCourseIds()),
        "课程已在其他对应组中，请先撤销原组再重新组织"
      );
    store.saveCorrespondence(c);
    return c;
  }
}
