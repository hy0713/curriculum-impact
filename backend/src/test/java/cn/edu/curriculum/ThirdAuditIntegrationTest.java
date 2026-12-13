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
import org.springframework.context.ApplicationContext;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.ReadinessState;

@SpringBootTest @ActiveProfiles("test")
class ThirdAuditIntegrationTest {
    @Autowired Store store;@Autowired CatalogService catalog;@Autowired ScheduleService schedule;@Autowired ScheduleInsightsService insights;
    @Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @Autowired ApplicationContext context;@Autowired ApiController controller;
    @BeforeEach void reset()throws Exception{
        for(String table:List.of("correspondence_audit","course_correspondence","schedule_scenario","course_mapping","prerequisite","course","curriculum_plan"))jdbc.update("DELETE FROM "+table);
        try(var in=new ClassPathResource("seed/workspace.json").getInputStream()){Workspace w=mapper.readValue(in,Workspace.class);w.plans().forEach(store::insertPlan);w.courses().forEach(store::insertCourse);w.prerequisites().forEach(store::savePrerequisite);}
    }
    @Test void savedTrialAlreadyMatchingRevisedSourceHasNoEffectiveMovesOrAffectedPaths()throws Exception{
        Course c=store.courses().stream().filter(x->x.planId().equals("2026")&&x.name().equals("C语言程序设计A")).findFirst().orElseThrow();
        var r=new ScheduleRequest("2026",List.of(new ScheduleMove(c.id(),"2","FIRST")),List.of(),Map.of(),true,List.of());
        Scenario saved=schedule.save(new SaveScenario("先保存，后修改原方案",r));
        catalog.saveCourse(new Course(c.id(),c.planId(),c.code(),c.name(),c.credits(),"2","FIRST",c.selectionGroup(),c.module(),c.included(),null,c.source(),c.sourcePage(),c.note()),true);
        var preview=schedule.preview(r);assertThat(preview.affected()).isEmpty();assertThat(preview.introduced()).isEmpty();
        var compared=insights.compare(new CompareRequest("2026",List.of(saved.id()),List.of(),Map.of(),true,List.of()));
        assertThat(compared.scenarios()).allSatisfy(column->assertThat(column.movedCourses()).isZero());
        assertThat(mapper.readValue(schedule.scenarios().get(0).payload(),ScheduleRequest.class).moves()).hasSize(1);
    }
    @Test void healthDoesNotClaimUpBeforeInitializationIsReady(){
        try{
            AvailabilityChangeEvent.publish(context,ReadinessState.REFUSING_TRAFFIC);
            assertThat(controller.health().get("status")).isEqualTo("STARTING");
        }finally{AvailabilityChangeEvent.publish(context,ReadinessState.ACCEPTING_TRAFFIC);}
        assertThat(controller.health().get("status")).isEqualTo("UP");
    }
}
