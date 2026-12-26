package cn.edu.curriculum;

import static cn.edu.curriculum.CatalogService.sameCourse;
import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class SeedInstaller implements ApplicationRunner {

  private record CollegeReview(List<Plan> plans, List<Course> courses, List<Prerequisite> prerequisites, Set<String> newCorrespondenceIds) {}

  private final Store store;
  private final ObjectMapper mapper;
  private final CorrespondenceService groups;
  private final boolean seed;

  SeedInstaller(Store store, ObjectMapper mapper, CorrespondenceService groups, @Value("${app.seed:true}") boolean seed) {
    this.store = store;
    this.mapper = mapper;
    this.groups = groups;
    this.seed = seed;
  }

  @Override
  @Transactional(rollbackFor = Exception.class)
  public void run(ApplicationArguments args) throws Exception {
    if (!seed) return;
    Set<String> known = store.initializedPlans();
    Set<String> existing = store.plans().stream().map(Plan::id).collect(Collectors.toSet());
    if (!known.contains("2022") && !known.contains("2026")) {
      try (var stream = new ClassPathResource("seed/workspace.json").getInputStream()) {
        var sample = mapper.readValue(stream, Workspace.class);
        if (existing.isEmpty()) installAdditionalPlans(sample);
        if (existing.isEmpty() || existing.containsAll(Set.of("2022", "2026"))) {
          groups.reviewCanonicalData();
          if (matchesOriginal(sample)) {
            if (store.findCourse("2026-C083") == null) {
              store.insertCourse(sample.courses().stream().filter(c -> c.id().equals("2026-C083")).findFirst().orElseThrow());
            }
            if (store.correspondences().stream().noneMatch(g -> g.oldPlanId().equals("2022") && g.newPlanId().equals("2026"))) {
              groups.infer("2022", "2026");
            }
          }
        }
      }
    }
    try (var stream = new ClassPathResource("seed/college-review-baseline.json").getInputStream()) {
      var baseline = mapper.readValue(stream, CollegeReview.class);
      for (String resource : List.of("seed/electronic-information.json", "seed/automation-college.json")) {
        try (var in = new ClassPathResource(resource).getInputStream()) {
          Workspace addition = mapper.readValue(in, Workspace.class);
          if (addition.plans().stream().allMatch(p -> known.contains(p.id()))) continue;
          installAdditionalPlans(addition);
          applyCollegeReview(addition, baseline, known);
        }
      }
    }
    for (Plan p : store.plans()) {
      if (!known.contains(p.id())) store.markInitialized(p.id(), existing.contains(p.id()) ? "MIGRATED" : "BUILTIN");
    }
  }

  // An unmarked legacy database may be missing the old cross-page course. IDs and names alone do not identify it.
  private boolean matchesOriginal(Workspace sample) {
    var actual = store.slice("2022", "2026");
    if (!Set.copyOf(actual.prerequisites()).equals(Set.copyOf(sample.prerequisites()))) return false;
    var rows = actual.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    int missing = rows.containsKey("2026-C083") ? 0 : 1;
    if (rows.size() + missing != sample.courses().size()) return false;
    return sample.courses().stream().allMatch(c ->
      (missing == 1 && c.id().equals("2026-C083")) || (rows.containsKey(c.id()) && sameCourse(c, rows.get(c.id()))));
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

  private void applyCollegeReview(Workspace reviewed, CollegeReview baseline, Set<String> known) {
    var earlierPlans = baseline.plans().stream().collect(Collectors.toMap(Plan::id, Function.identity()));
    for (Plan plan : reviewed.plans()) {
      if (known.contains(plan.id())) continue;
      Plan earlier = earlierPlans.get(plan.id());
      if (earlier != null) store.updatePlanRule(plan.id(), earlier.directionRule(), plan.directionRule());
    }

    var earlierCourses = baseline.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    var currentCourses = store.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    for (Course course : reviewed.courses()) {
      if (known.contains(course.planId())) continue;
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
      if (known.contains(edge.planId())) continue;
      if (earlierEdges.containsKey(edge.id()) && earlierEdges.get(edge.id()).equals(currentEdges.get(edge.id()))) {
        store.savePrerequisite(edge);
      }
    }

    var sourceCourses = reviewed.courses().stream().collect(Collectors.toMap(Course::id, Function.identity()));
    var mappings = store.mappings();
    var groups = store.correspondences();
    for (Correspondence group : reviewed.correspondences()) {
      if (known.contains(group.oldPlanId()) || known.contains(group.newPlanId())) continue;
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
}
