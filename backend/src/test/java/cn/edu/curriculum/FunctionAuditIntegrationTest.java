package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest @ActiveProfiles("test")
class FunctionAuditIntegrationTest {
    @Autowired Store store;@Autowired CatalogService catalog;@Autowired CorrespondenceService correspondence;
    @Autowired AnalysisService analysis;@Autowired ReportService report;
    @Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @BeforeEach void reset()throws Exception{
        for(String table:List.of("correspondence_audit","course_correspondence","schedule_scenario","course_mapping","prerequisite","course","curriculum_plan"))jdbc.update("DELETE FROM "+table);
        try(var in=new ClassPathResource("seed/workspace.json").getInputStream()){Workspace w=mapper.readValue(in,Workspace.class);w.plans().forEach(store::insertPlan);w.courses().forEach(store::insertCourse);w.prerequisites().forEach(store::savePrerequisite);}
    }
    AnalysisRequest request(){return new AnalysisRequest("2022","2026",List.of(),List.of(),Map.of(),true);}
    @Test void legacyMappingCannotSilentlyOverrideAnActiveCorrespondenceGroup()throws Exception{
        correspondence.infer("2022","2026");var group=store.correspondences().stream().filter(g->g.oldCourseIds().size()==1&&g.newCourseIds().size()==1).findFirst().orElseThrow();
        assertThatThrownBy(()->catalog.confirm(new Mapping("", "2022","2026",group.oldCourseIds().get(0),group.newCourseIds().get(0),"重复对应"))).hasMessageContaining("对应组");
        assertThat(store.mappings()).isEmpty();assertThat(analysis.analyze(request()).changes()).hasSize(81);
    }
    @Test void oneSidedLegacyMappingsCanCoexistWithUnrelatedGroups()throws Exception{
        correspondence.infer("2022","2026");
        for(String plan:List.of("2022","2026"))catalog.saveCourse(new Course("AUDIT_"+plan,plan,"","独立测试课程",java.math.BigDecimal.ONE,"1","FIRST","REQUIRED","",true,null,"人工测试",0,""),false);
        catalog.confirm(new Mapping("","2022","2026",null,"AUDIT_2026","独立新增"));
        catalog.confirm(new Mapping("","2022","2026","AUDIT_2022",null,"独立删除"));
        Correspondence group=store.correspondences().get(0);assertThat(correspondence.save(group)).isEqualTo(group);
        assertThat(analysis.analyze(request()).changes()).filteredOn(x->x.newCourse()!=null&&x.newCourse().id().equals("AUDIT_2026")).singleElement().satisfies(x->assertThat(x.status()).isEqualTo("ADDED"));
        assertThat(analysis.analyze(request()).changes()).filteredOn(x->x.oldCourse()!=null&&x.oldCourse().id().equals("AUDIT_2022")).singleElement().satisfies(x->assertThat(x.status()).isEqualTo("REMOVED"));
    }
    @Test void defaultCreditAttributionChangesAreVisibleInDifferences()throws Exception{
        correspondence.infer("2022","2026");Course c=catalog.course("2026-C066");
        assertThat(analysis.analyze(request()).changes()).filteredOn(x->x.correspondenceType().equals("MERGE")).allSatisfy(x->assertThat(x.changes()).doesNotContain("学分归属学期调整"));
        catalog.saveCourse(new Course(c.id(),c.planId(),c.code(),c.name(),c.credits(),c.semester(),c.period(),c.selectionGroup(),c.module(),c.included(),7,c.source(),c.sourcePage(),c.note()),true);
        assertThat(analysis.analyze(request()).changes()).filteredOn(x->x.newCourses().stream().anyMatch(n->n.id().equals(c.id()))).singleElement().satisfies(x->assertThat(x.changes()).contains("学分归属学期调整"));
    }
    @Test void exportedComparisonIncludesHalfSemesterAndCreditAttribution()throws Exception{
        correspondence.infer("2022","2026");catalog.savePrerequisite(new Prerequisite("AUDIT_CYCLE","2026","2026-C083","2026-C083","面向对象","面向对象","人工测试",0,"",true));String html=report.report(request(),null);
        for(String text:List.of("上半学期","下半学期","学分归第8学期"))assertThat(html.contains(text)).as(text).isTrue();
        assertThat(html.contains("第0页")).isFalse();
    }
    @Test void combinedRangeAndAlternativeTermsIncludeEveryAllowedSemester(){
        Course c=new Course("AUDIT_RANGE","2026","","区间与任选",java.math.BigDecimal.ONE,"1-3/5","UNKNOWN","REQUIRED","",true,2,"人工测试",0,"");
        catalog.saveCourse(c,false);
        assertThat(AnalysisService.semesters(c.semester())).containsExactly(1,2,3,5);
        assertThat(analysis.analyze(request()).newCredits().semesters().get(1).courseIds()).contains(c.id());
    }
}
