package cn.edu.curriculum;

import static cn.edu.curriculum.AnalysisService.semesters;
import static cn.edu.curriculum.Model.*;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

final class Credits {

  static CreditSummary calculate(List<Course> all, String planId, List<String> selection, Map<String, Integer> overrides) {
    Set<String> selected = new HashSet<>(selection);
    Set<String> ids = all.stream().map(Course::id).collect(Collectors.toSet());
    CatalogService.require(ids.containsAll(selected), "勾选课程中有不属于当前方案的记录");
    List<List<String>> semesterIds = new ArrayList<>();
    List<BigDecimal> values = new ArrayList<>();
    for (int i = 0; i < 8; i++) {
      semesterIds.add(new ArrayList<>());
      values.add(BigDecimal.ZERO);
    }
    List<String> unallocated = new ArrayList<>(),
      excluded = new ArrayList<>(),
      unselected = new ArrayList<>(),
      warnings = new ArrayList<>();
    for (Course c : all) {
      if (!c.included()) {
        excluded.add(c.id());
        continue;
      }
      if (!c.selectionGroup().equals("REQUIRED") && !selected.contains(c.id())) {
        unselected.add(c.id());
        continue;
      }
      Integer semester = overrides.get(c.id());
      if (semester == null) semester = c.creditSemester();
      if (semester == null) {
        List<Integer> terms = semesters(c.semester());
        if (terms.size() == 1) semester = terms.get(0);
      }
      if (semester == null) {
        unallocated.add(c.id());
        continue;
      }
      CatalogService.require(semester >= 1 && semester <= 8, "学分分配学期必须在1—8之间");
      List<Integer> allowed = semesters(c.semester());
      if (!allowed.isEmpty()) CatalogService.require(allowed.contains(semester), c.name() + "的学分归属学期不在原文执行学期范围内");
      values.set(semester - 1, values.get(semester - 1).add(c.credits()));
      semesterIds.get(semester - 1).add(c.id());
    }
    if (!unallocated.isEmpty()) warnings.add("有" + unallocated.size() + "门纳入范围的课程尚未分配学期，合计暂未计入这些课程学分。");
    if (!unselected.isEmpty()) warnings.add("未选择的方向与选修课未计入；当前合计不等于毕业学分要求。");
    List<Course> chosen = all
      .stream()
      .filter(c -> selected.contains(c.id()) && c.included())
      .toList();
    Set<String> dirs = chosen
      .stream()
      .map(Course::selectionGroup)
      .filter(g -> g.startsWith("DIR_"))
      .collect(Collectors.toSet());
    if (planId.equals("2026") && dirs.size() != 2) warnings.add("2026版专业方向应选四个中的两个；当前选择尚未满足该规则。");
    if (
      planId.equals("2022") &&
      (!dirs.contains("DIR_4") ||
        dirs
          .stream()
          .filter(g -> !g.equals("DIR_4"))
          .count() < 1)
    ) warnings.add("2022版需方向4及方向1—3中至少一个；当前选择尚未满足该规则。");
    boolean electronicInformation = Set.of("EIS-2022", "EIS-2024").contains(planId);
    if (electronicInformation) {
      electronicInformationCreditWarnings(all, chosen, selected, warnings);
    } else {
      for (String dir : dirs)
        if (
          all
            .stream()
            .filter(c -> c.included() && c.selectionGroup().equals(dir))
            .anyMatch(c -> !selected.contains(c.id()))
        ) warnings.add(dir + "尚未成组选择全部课程。");
    }
    automationCollegeCreditWarnings(planId, chosen, dirs, warnings);
    if (planId.equals("2026")) {
      boolean system = chosen.stream().anyMatch(c -> c.selectionGroup().equals("SPECIAL_SYSTEM"));
      boolean vision = chosen.stream().anyMatch(c -> c.selectionGroup().equals("SPECIAL_VISION"));
      if (
        system == vision || sumGroup(chosen, "SPECIAL_SYSTEM").add(sumGroup(chosen, "SPECIAL_VISION")).compareTo(new BigDecimal("4")) < 0
      ) warnings.add("专业特色需系统研发或智能视觉二选一，所选方向至少4学分。");
      if (sumGroup(chosen, "ELECTIVE").compareTo(new BigDecimal("5")) < 0) warnings.add("其他专业特色选修当前不足5学分。");
      if (sumGroup(chosen, "CROSS").compareTo(new BigDecimal("2")) < 0) warnings.add("交叉融合当前不足2学分。");
    }
    List<SemesterCredit> semesters = new ArrayList<>();
    for (int i = 0; i < 8; i++) semesters.add(new SemesterCredit(i + 1, values.get(i), semesterIds.get(i)));
    return new CreditSummary(
      planId,
      semesters,
      values.stream().reduce(BigDecimal.ZERO, BigDecimal::add),
      unallocated,
      excluded,
      unselected,
      warnings
    );
  }

  private static final Map<String, Integer> AUTOMATION_ELECTIVE_CREDITS = Map.of(
    "AUT-2018",
    10,
    "AUT-2020",
    10,
    "MEC-2018",
    8,
    "ELE-2018",
    6,
    "MET-2018",
    8,
    "ROB-2018",
    12,
    "ROB-2020",
    10
  );
  private static final List<List<String>> AUTOMATION_ALTERNATIVES = List.of(
    List.of("AM116A", "EI005A"),
    List.of("AM118A", "AM119A"),
    List.of("AM120A", "AM123A")
  );

  private static void automationCollegeCreditWarnings(String planId, List<Course> chosen, Set<String> directions, List<String> warnings) {
    Integer minimum = AUTOMATION_ELECTIVE_CREDITS.get(planId);
    if (minimum == null) return;
    BigDecimal elective = sumGroup(chosen, "ELECTIVE");
    BigDecimal restricted = sumGroup(chosen, "ELECTIVE_REQUIRED");
    if (elective.add(restricted).compareTo(BigDecimal.valueOf(minimum)) < 0) {
      warnings.add("专业选修合计至少" + minimum + "学分，当前选课尚未达到。");
    }
    if (
      chosen
        .stream()
        .filter(c -> c.selectionGroup().equals("ELECTIVE_INNOVATION"))
        .count() != 2
    ) {
      warnings.add("创新创业类四门备选课程需任选两门，请核对当前选课。");
    }
    switch (planId) {
      case "AUT-2018", "AUT-2020" -> {
        for (List<String> pair : AUTOMATION_ALTERNATIVES) {
          List<Course> matching = chosen
            .stream()
            .filter(c -> pair.contains(c.code()))
            .toList();
          if (matching.stream().map(Course::code).distinct().count() == pair.size()) {
            warnings.add(matching.stream().map(Course::name).distinct().collect(Collectors.joining("与")) + "为同一限选组，最多选一门。");
          }
        }
      }
      case "ELE-2018" -> {
        if (directions.stream().filter(Set.of("DIR_1", "DIR_2")::contains).count() != 1) {
          warnings.add("电气工程及其自动化2018版需选择一个专业方向，方向必修共6学分。");
        }
        if (
          chosen
            .stream()
            .filter(c -> c.selectionGroup().equals("ELECTIVE"))
            .count() < 3
        ) {
          warnings.add("专业选修至少选择3门。");
        }
      }
      case "ROB-2018" -> {
        if (restricted.compareTo(BigDecimal.TEN) < 0) warnings.add("专业限选课程至少10学分。");
      }
      case "ROB-2020" -> {
        if (restricted.compareTo(BigDecimal.valueOf(6)) < 0) warnings.add("专业必选课程至少6学分。");
        if (elective.compareTo(BigDecimal.valueOf(4)) < 0) warnings.add("专业任选课程至少4学分。");
      }
    }
  }

  private static void electronicInformationCreditWarnings(List<Course> all, List<Course> chosen, Set<String> selected, List<String> warnings) {
    List<String> directions = List.of("DIR_ANTENNA", "DIR_CIRCUIT");
    BigDecimal completedDirection = null;
    for (String direction : directions) {
      var courses = all
        .stream()
        .filter(c -> c.included() && c.selectionGroup().equals(direction))
        .toList();
      BigDecimal credits = sumGroup(courses, direction);
      if (credits.compareTo(BigDecimal.valueOf(6)) >= 0 && courses.stream().allMatch(c -> selected.contains(c.id()))) {
        completedDirection = completedDirection == null ? credits : completedDirection.min(credits);
      }
    }
    if (completedDirection == null) warnings.add("电子信息科学与技术专业需完整修读天线或电路方向，所选方向要求6学分。");
    BigDecimal electives = sumGroup(chosen, "ELECTIVE");
    BigDecimal directionCredits = sumGroup(chosen, "DIR_ANTENNA").add(sumGroup(chosen, "DIR_CIRCUIT"));
    if (completedDirection != null) electives = electives.add(directionCredits.subtract(completedDirection));
    if (electives.compareTo(BigDecimal.valueOf(4)) < 0) warnings.add("电子信息科学与技术专业的专业任选当前不足4学分。");
    if (sumGroup(chosen, "ELECTIVE_INNOVATION").compareTo(BigDecimal.valueOf(2)) < 0) warnings.add(
      "电子信息科学与技术专业的创新创业课程当前不足2学分。"
    );
  }

  private static BigDecimal sumGroup(List<Course> courses, String group) {
    return courses
      .stream()
      .filter(c -> c.selectionGroup().equals(group))
      .map(Course::credits)
      .reduce(BigDecimal.ZERO, BigDecimal::add);
  }
}
