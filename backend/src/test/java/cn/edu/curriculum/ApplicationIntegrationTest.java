package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test")
class ApplicationIntegrationTest {
    @Autowired Store store;
    @Autowired CatalogService catalog;
    @Autowired AnalysisService analysis;
    @Autowired CsvService csv;
    @Autowired ScheduleService schedule;
    @Autowired ObjectMapper mapper;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;
    @Autowired ScheduleInsightsService insights;
    @BeforeEach void reset() throws Exception {
        jdbc.update("DELETE FROM correspondence_audit");jdbc.update("DELETE FROM course_correspondence");jdbc.update("DELETE FROM schedule_scenario");jdbc.update("DELETE FROM course_mapping");jdbc.update("DELETE FROM prerequisite");jdbc.update("DELETE FROM course");jdbc.update("DELETE FROM curriculum_plan");
        try(var in=new ClassPathResource("seed/workspace.json").getInputStream()) {Workspace w=mapper.readValue(in,Workspace.class);w.plans().forEach(store::insertPlan);w.courses().forEach(store::insertCourse);w.prerequisites().forEach(store::savePrerequisite);}
    }
    Course find(String plan,String name){return store.courses().stream().filter(c->c.planId().equals(plan)&&c.name().equals(name)).findFirst().orElseThrow();}
    AnalysisRequest request(){return new AnalysisRequest("2022","2026",List.of(),List.of(),Map.of(),true);}
    @Test void incompleteTrialRequestsReturnValidationErrors() throws Exception {
        var requests = Map.of(
                "/api/scenarios/preview", """
                        {"planId":"2026","moves":[null]}
                        """,
                "/api/scenarios/preflight", "{}",
                "/api/scenarios/repairs", """
                        {"maxExtraCourses":1}
                        """,
                "/api/scenarios", """
                        {"name":"缺少试调设置"}
                        """,
                "/api/scenarios/report", """
                        {"planId":"2026","timetable":[null]}
                        """);
        for (var entry : requests.entrySet()) {
            mvc.perform(post(entry.getKey()).contentType("application/json").content(entry.getValue()))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").isNotEmpty());
        }
        assertThat(schedule.scenarios()).isEmpty();
    }
    @Test void courseEditCannotPersistAnOutOfRangeCreditSemester()throws Exception{
        Course original=find("2026","毕业设计（论文）");
        Map<String,Object> fields=mapper.convertValue(original,new com.fasterxml.jackson.core.type.TypeReference<Map<String,Object>>(){});
        fields.put("semester","6");
        mvc.perform(put("/api/courses/"+original.id()).contentType("application/json").content(mapper.writeValueAsBytes(fields))).andExpect(status().isBadRequest());
        assertThat(find("2026","毕业设计（论文）")).isEqualTo(original);
        assertThat(analysis.analyze(request()).newCredits().semesters().get(7).credits()).isEqualByComparingTo("14");
    }
    @Test void realSeedHasExpectedRecordCountsAndDuplicateCodesArePreserved(){
        assertThat(store.courses()).hasSize(162);assertThat(store.prerequisites()).hasSize(88);
        assertThat(store.courses().stream().filter(c->c.planId().equals("2026")&&c.code().equals("OT014A"))).hasSize(2);
        var a=analysis.analyze(request());assertThat(a.unresolvedOld()).isEqualTo(8);assertThat(a.unresolvedNew()).isEqualTo(1);
    }
    @Test void confirmMappingPersistsAndRejectsDuplicateAndWrongVersion(){
        var a=find("2022","Python程序设计");var b=find("2026","Python程序设计");
        Mapping m=new Mapping("","2022","2026",a.id(),b.id(),"人工确认");catalog.confirm(m);
        assertThat(store.mappings()).hasSize(1);assertThat(analysis.analyze(request()).changes()).anyMatch(c->c.status().equals("CHANGED")&&c.changes().contains("开课时间调整"));
        assertThatThrownBy(()->catalog.confirm(m)).hasMessageContaining("已经确认");
        assertThatThrownBy(()->catalog.confirm(new Mapping("","2022","2026",b.id(),a.id(),"错误版本"))).hasMessageContaining("不属于");
    }
    @Test void csvFailureRollsBackAllRowsAndReplacement(){
        String data="id,name,credits,semester,period,selectionGroup\nTEST-A,有效课程,2,1,FIRST,REQUIRED\nTEST-B,错误课程,-1,2,FIRST,REQUIRED\n";
        assertThatThrownBy(()->csv.importCourses("2022",new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)),true)).hasMessageContaining("第3行");
        assertThat(store.courses()).hasSize(162);assertThat(store.prerequisites()).hasSize(88);
        assertThat(store.courses()).noneMatch(c->c.id().equals("TEST-A"));
    }
    @Test void csvHandlesBomQuotedCommaAndMultilineNotes() throws Exception {
        String data="\ufeffid,name,credits,semester,period,selectionGroup,note\r\nTEST-A,\"课程,示例\",2.5,2,FIRST,ELECTIVE,\"第一行\n第二行\"\r\n";
        assertThat(csv.importCourses("2022",new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)),false)).isEqualTo(1);
        assertThat(catalog.course("TEST-A").name()).isEqualTo("课程,示例");assertThat(catalog.course("TEST-A").note()).contains("\n");
    }
    @Test void malformedCsvAlsoRollsBackReplacement() {
        String data="id,name,credits,semester,period,selectionGroup\nTEST-A,有效课程,2,1,FIRST,REQUIRED\nTEST-B,\"未结束引号,2,2,FIRST,REQUIRED\n";
        assertThatThrownBy(()->csv.importCourses("2022",new ByteArrayInputStream(data.getBytes(StandardCharsets.UTF_8)),true)).isInstanceOf(Exception.class);
        assertThat(store.courses()).hasSize(162);assertThat(store.prerequisites()).hasSize(88);
    }
    @Test void trialReportIncludesMovesAndBeforeAfterFindings() throws Exception {
        Course b=find("2026","Python程序设计");
        var trial=new ScheduleRequest("2026",List.of(new ScheduleMove(b.id(),"1","FIRST")),List.of(b.id()),Map.of(),true);
        mvc.perform(post("/api/scenarios/report").contentType("application/json").content(mapper.writeValueAsBytes(trial)))
            .andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("试调新增问题")))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("Python程序设计")));
    }
    @Test void innovationHttpEndpointsAndComparisonReportWork()throws Exception{
        Course b=find("2026","Python程序设计");var trial=new ScheduleRequest("2026",List.of(new ScheduleMove(b.id(),"2","SECOND")),List.of(b.id()),Map.of(),true);
        mvc.perform(post("/api/scenarios/preflight").contentType("application/json").content(mapper.writeValueAsBytes(new PlacementRequest(trial,b.id())))).andExpect(status().isOk()).andExpect(jsonPath("$.placements.length()").value(32));
        var saved=schedule.save(new SaveScenario("对比样本",trial));var compare=new CompareRequest("2026",List.of(saved.id()),List.of(b.id()),Map.of(),true,List.of());
        mvc.perform(post("/api/scenarios/compare/report").contentType("application/json").content(mapper.writeValueAsBytes(compare))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("非强制时间提醒")));
        var malformed=new MockMultipartFile("file","bad.csv","text/csv","name,credits,semester,period,selectionGroup\n\"未闭合,2,2,FIRST,REQUIRED".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/plans/2026/import/courses").file(malformed).param("replace","true")).andExpect(status().isBadRequest());assertThat(store.courses()).hasSize(162);
    }
    @Test void previewDetectsIntroducedAndResolvedProblemsWithoutMutatingOriginal(){
        Course a=find("2026","C语言程序设计A"),b=find("2026","Python程序设计");
        var r=new ScheduleRequest("2026",List.of(new ScheduleMove(b.id(),"1","FIRST")),List.of(b.id()),Map.of(),true);
        var p=schedule.preview(r);
        assertThat(p.introduced()).anyMatch(x->x.fromId().equals(a.id())&&x.toId().equals(b.id())&&x.severity().equals("ERROR"));
        assertThat(catalog.course(b.id()).period()).isEqualTo("SECOND");
        Course vision=find("2026","计算机视觉");
        var fixed=schedule.preview(new ScheduleRequest("2026",List.of(new ScheduleMove(vision.id(),"4","SECOND")),List.of(vision.id()),Map.of(),true));
        assertThat(fixed.resolved()).anyMatch(x->x.message().contains("无人机飞行导论"));
    }
    @Test void scenariosPersistSettingsAndRejectInvalidPlanCoursePair() throws Exception {
        Course b=find("2026","Python程序设计");var r=new ScheduleRequest("2026",List.of(new ScheduleMove(b.id(),"2","FIRST")),List.of(b.id()),Map.of(),true);
        var saved=schedule.save(new SaveScenario("Python试调",r));assertThat(schedule.scenarios()).singleElement().satisfies(x->assertThat(x.payload()).contains(b.id()));
        schedule.delete(saved.id());assertThat(schedule.scenarios()).isEmpty();
        assertThatThrownBy(()->schedule.preview(new ScheduleRequest("2022",r.moves(),List.of(),Map.of(),true))).hasMessageContaining("当前版本");
    }
    @Test void apiReturnsStructuredErrorsAndReportWithSourceCoverage() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
        mvc.perform(post("/api/analysis").contentType("application/json").content(mapper.writeValueAsBytes(request()))).andExpect(status().isOk()).andExpect(jsonPath("$.unresolvedNew").value(1));
        mvc.perform(post("/api/analysis").contentType("application/json").content("{bad")).andExpect(status().isBadRequest()).andExpect(jsonPath("$.detail").exists());
        mvc.perform(post("/api/reports/html").contentType("application/json").content(mapper.writeValueAsBytes(request()))).andExpect(status().isOk()).andExpect(content().string(org.hamcrest.Matchers.containsString("未绑定先修项")));
        assertThat(mvc.perform(post("/api/reports/html").contentType("application/json").content(mapper.writeValueAsBytes(request()))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8)).doesNotContain("系统推断","置信");
    }
    @Test void multipartImportAndExportTemplateWork() throws Exception {
        var file=new MockMultipartFile("file","courses.csv","text/csv","name,credits,semester,period,selectionGroup\n新增示例,2,3,FIRST,ELECTIVE\n".getBytes(StandardCharsets.UTF_8));
        mvc.perform(multipart("/api/plans/2026/import/courses").file(file)).andExpect(status().isOk()).andExpect(jsonPath("$.imported").value(1));
        mvc.perform(get("/api/plans/2026/export/courses?template=true")).andExpect(status().isOk()).andExpect(header().string("Content-Disposition",org.hamcrest.Matchers.containsString("template.csv")));
    }
    @Test void htmlEscapesUserProvidedCourseNames() throws Exception {
        var a=find("2026","Python程序设计");
        catalog.saveCourse(new Course(a.id(),a.planId(),a.code(),"<script>alert(1)</script>",a.credits(),a.semester(),a.period(),a.selectionGroup(),a.module(),a.included(),a.creditSemester(),a.source(),a.sourcePage(),a.note()),true);
        String html=mvc.perform(post("/api/reports/html").contentType("application/json").content(mapper.writeValueAsBytes(request()))).andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(html).contains("&lt;script&gt;").doesNotContain("<script>alert");
    }
}
