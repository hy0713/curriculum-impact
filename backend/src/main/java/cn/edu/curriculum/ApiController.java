package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static cn.edu.curriculum.Revision.*;

import cn.edu.curriculum.Model.Mapping;
import java.io.IOException;
import java.util.List;
import java.util.Map;
import org.springframework.boot.availability.ApplicationAvailability;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api")
public record ApiController(
  Store store,
  CatalogService catalog,
  AnalysisService analysis,
  CsvService csv,
  ReportService report,
  ApplicationAvailability availability,
  CorrespondenceService groups,
  ScheduleService schedule,
  ScheduleInsightsService insights,
  RevisionService revisionService
) {
  @GetMapping("/health")
  public Map<String, Object> health() {
    return Map.of(
      "status",
      availability.getReadinessState() == ReadinessState.ACCEPTING_TRAFFIC ? "UP" : "STARTING",
      "application",
      "curriculum-impact"
    );
  }

  @GetMapping("/workspace")
  public Workspace workspace() {
    return store.workspace();
  }

  @PostMapping("/analysis")
  public Analysis analyze(@RequestBody AnalysisRequest r) {
    return analysis.analyze(r);
  }

  @PostMapping("/impact/{courseId}")
  public Impact impact(@PathVariable String courseId, @RequestBody AnalysisRequest r) {
    return analysis.impact(r, courseId);
  }

  @PutMapping("/courses/{id}")
  public Course editCourse(@PathVariable String id, @RequestBody Course c) {
    CatalogService.require(id.equals(c.id()), "路径和课程编号不一致");
    return catalog.saveCourse(c, true);
  }

  @PostMapping("/courses")
  public Course addCourse(@RequestBody Course c) {
    return catalog.saveCourse(c, false);
  }

  @PostMapping("/prerequisites")
  public Prerequisite relation(@RequestBody Prerequisite p) {
    return catalog.savePrerequisite(p);
  }

  @DeleteMapping("/prerequisites/{id}")
  public void deleteRelation(@PathVariable String id) {
    store.deletePrerequisite(id);
  }

  @PostMapping("/mappings")
  public Mapping confirm(@RequestBody Mapping m) {
    return catalog.confirm(m);
  }

  @DeleteMapping("/mappings/{id}")
  public void undo(@PathVariable String id) {
    store.deleteMapping(id);
  }

  @PostMapping("/plans/{id}/import/{kind}")
  public Map<String, Integer> importData(
    @PathVariable String id,
    @PathVariable String kind,
    @RequestParam MultipartFile file,
    @RequestParam(defaultValue = "false") boolean replace
  ) throws IOException {
    CatalogService.require(!file.isEmpty(), "请选择CSV文件");
    CatalogService.require(kind.equals("courses") || kind.equals("prerequisites"), "导入类型不正确");
    CatalogService.require(!replace || kind.equals("courses"), "替换模式仅用于课程表；先修关系请追加或编辑");
    int count = kind.equals("courses") ? csv.importCourses(id, file.getInputStream(), replace) : csv.importPrerequisites(id, file.getInputStream());
    return Map.of("imported", count);
  }

  @GetMapping("/plans/{id}/export/{kind}")
  public ResponseEntity<byte[]> export(
    @PathVariable String id,
    @PathVariable String kind,
    @RequestParam(defaultValue = "false") boolean template
  ) throws IOException {
    catalog.plan(id);
    CatalogService.require(kind.equals("courses") || kind.equals("prerequisites"), "导出类型不正确");
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + id + "-" + kind + (template ? "-template" : "") + ".csv\"")
      .contentType(MediaType.parseMediaType("text/csv;charset=UTF-8"))
      .body(kind.equals("courses") ? csv.exportCourses(id, template) : csv.exportPrerequisites(id, template));
  }

  @GetMapping("/correspondences")
  public List<Correspondence> correspondences() {
    return store.correspondences();
  }

  @PostMapping("/correspondences")
  public Correspondence save(@RequestBody Correspondence c) {
    return groups.save(c);
  }

  @GetMapping("/correspondences/{id}/history")
  public List<Map<String, Object>> history(@PathVariable String id) {
    return store.correspondenceHistory(id);
  }

  @PostMapping("/correspondences/infer")
  public Map<String, Integer> infer(@RequestBody Map<String, String> r) throws java.io.IOException {
    return Map.of("inferred", groups.infer(r.get("oldPlanId"), r.get("newPlanId")));
  }

  @PostMapping("/scenarios/preflight")
  public Preflight preflight(@RequestBody PlacementRequest r) {
    return insights.preflight(r);
  }

  @PostMapping("/scenarios/repairs")
  public Repairs repairs(@RequestBody RepairRequest r) {
    return insights.repairs(r);
  }

  @PostMapping("/scenarios/compare")
  public Comparison compare(@RequestBody CompareRequest r) {
    return insights.compare(r);
  }

  @PostMapping("/scenarios/preview")
  public SchedulePreview preview(@RequestBody ScheduleRequest r) {
    return schedule.preview(r);
  }

  @GetMapping("/scenarios")
  public List<Scenario> scenarios() {
    return schedule.scenarios();
  }

  @PostMapping("/scenarios")
  public Scenario save(@RequestBody SaveScenario input) throws IOException {
    return schedule.save(input);
  }

  @DeleteMapping("/scenarios/{id}")
  public void delete(@PathVariable String id) {
    schedule.delete(id);
  }

  @GetMapping("/revisions")
  public List<Entry> revisions() {
    return revisionService.list();
  }

  @PostMapping("/revisions")
  public Detail create(@RequestBody Create input) {
    return revisionService.create(input);
  }

  @PostMapping("/revisions/from-trial")
  public Detail fromTrial(@RequestBody FromTrial input) {
    return revisionService.fromTrial(input);
  }

  @GetMapping("/revisions/{id}")
  public Detail detail(@PathVariable String id) {
    return revisionService.detail(id);
  }

  @PutMapping("/revisions/{id}")
  public Detail save(@PathVariable String id, @RequestBody Save input) {
    return revisionService.save(id, input);
  }

  @PostMapping("/revisions/{id}/finalize")
  public Detail finalizeRevision(@PathVariable String id, @RequestBody Finalize input) {
    return revisionService.finalizeRevision(id, input);
  }

  private static ResponseEntity<String> html(String name, String content) {
    return ResponseEntity.ok()
      .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"curriculum-" + name + ".html\"")
      .contentType(MediaType.parseMediaType("text/html;charset=UTF-8"))
      .body(content);
  }

  @PostMapping("/reports/html")
  public ResponseEntity<String> report(@RequestBody AnalysisRequest input, @RequestParam(required = false) String focus) {
    return html("impact-report", report.report(input, focus));
  }

  @PostMapping("/scenarios/report")
  public ResponseEntity<String> scheduleReport(@RequestBody ScheduleRequest input) {
    return html("schedule-report", report.scheduleReport(input));
  }

  @PostMapping("/scenarios/compare/report")
  public ResponseEntity<String> comparisonReport(@RequestBody CompareRequest input) {
    return html("comparison-report", report.comparisonReport(input));
  }

  @GetMapping("/revisions/{id}/report")
  public ResponseEntity<String> revisionReport(@PathVariable String id) {
    return html("revision", report.revisionReport(revisionService.detail(id)));
  }
}
