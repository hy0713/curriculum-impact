package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import java.util.List;
import java.util.Map;

public final class Revision {

  private Revision() {}

  public record Create(String name, String planId, String parentId) {}

  public record FromTrial(String name, String planVersion, ScheduleRequest request) {}

  public record TrialSource(String planVersion, Map<String, Integer> semesterOverrides) {}

  public record Save(int editVersion, Draft draft) {}

  public record Finalize(int editVersion, boolean acknowledged) {}

  public record Draft(List<Course> courses, List<Prerequisite> prerequisites, List<String> selectedIds, boolean allowSameSemesterHalves) {}

  public record Baseline(String label, String parentId, Plan plan, Draft data, CreditSummary parentCredits, TrialSource trial) {}

  public record Entry(String id, String name, String createdAt, String finalizedAt, int editVersion) {}

  public record Detail(Entry entry, Baseline baseline, Draft draft, Review review) {}

  public record FieldChange(String field, String before, String after) {}

  public record ItemChange(String id, String name, String status, List<FieldChange> fields) {}

  public record CourseImpact(String course, String scope, List<ImpactNode> paths) {}

  public record Review(
    List<ItemChange> courses,
    List<ItemChange> prerequisites,
    CreditSummary beforeCredits,
    CreditSummary afterCredits,
    List<Conflict> blockers,
    List<Conflict> introduced,
    List<Conflict> resolved,
    List<String> warnings,
    List<CourseImpact> impacts,
    Coverage coverage
  ) {}
}
