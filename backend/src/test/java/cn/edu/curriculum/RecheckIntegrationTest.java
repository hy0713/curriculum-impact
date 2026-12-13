package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import java.io.*;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest @ActiveProfiles("test")
class RecheckIntegrationTest {
    @Autowired Store store;@Autowired CatalogService catalog;@Autowired CsvService csv;
    @Autowired ObjectMapper mapper;@Autowired JdbcTemplate jdbc;
    @BeforeEach void reset()throws Exception{
        for(String table:List.of("correspondence_audit","course_correspondence","schedule_scenario","course_mapping","prerequisite","course","curriculum_plan"))jdbc.update("DELETE FROM "+table);
        try(var in=new ClassPathResource("seed/workspace.json").getInputStream()){Workspace w=mapper.readValue(in,Workspace.class);w.plans().forEach(store::insertPlan);w.courses().forEach(store::insertCourse);w.prerequisites().forEach(store::savePrerequisite);}
    }
    InputStream input(String text){return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));}
    byte[] corrupted(String before,String after)throws Exception{var out=new ByteArrayOutputStream();out.write(before.getBytes(StandardCharsets.UTF_8));out.write(0xff);out.write(after.getBytes(StandardCharsets.UTF_8));return out.toByteArray();}
    @Test void truncatedCourseRowDoesNotSilentlyDefaultItsMissingRequiredColumns(){
        var original=store.workspace();String file="name,credits,semester,period,selectionGroup\n完整行,2,1,FIRST,REQUIRED\n截断行,2,1\n";
        assertThatThrownBy(()->csv.importCourses("2026",input(file),true)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("列数");
        assertThat(store.workspace()).isEqualTo(original);
    }
    @Test void duplicateHeaderNamesAreRejectedForCurriculumImports(){
        var original=store.workspace();
        assertThatThrownBy(()->csv.importCourses("2026",input("name,name,credits,semester,period,selectionGroup\n原名,被覆盖的名称,2,1,FIRST,REQUIRED\n"),true)).hasMessageContaining("重复");
        assertThat(store.workspace()).isEqualTo(original);
    }
    @Test void invalidUtf8CourseFileIsRejectedWithoutReplacingThePlan()throws Exception{
        var original=store.workspace();StringBuilder prefix=new StringBuilder("name,credits,semester,period,selectionGroup\n");
        // 超过解码缓冲区，确保前面合法记录已经处理后才遇到损坏字节。
        for(int i=0;i<100;i++)prefix.append("valid").append(i).append("x".repeat(100)).append(",2,1,FIRST,REQUIRED\n");
        byte[] bytes=corrupted(prefix+"损坏",",2,1,FIRST,REQUIRED\n");
        assertThatThrownBy(()->csv.importCourses("2026",new ByteArrayInputStream(bytes),true)).isInstanceOfAny(IOException.class,UncheckedIOException.class);
        assertThat(store.workspace()).isEqualTo(original);
    }
    @Test void exportAndReimportPreserveQuotedMultilineCoursesAndDisabledEdges()throws Exception{
        store.insertPlan(new Plan("ROUND","往返验证","计算机科学与技术","测试","测试",BigDecimal.ZERO,""));
        for(String id:List.of("ROUND_A","ROUND_B"))catalog.saveCourse(new Course(id,"ROUND","代码,\"A\"","课程,\"名称\""+id,new BigDecimal("2.25"),"1-3/5","FIRST","REQUIRED","模块",true,2,"来源,说明",0,"第一行\n第二行"),false);
        catalog.savePrerequisite(new Prerequisite("ROUND_EDGE","ROUND","ROUND_A","ROUND_B","前序,课程","后续\"课程","人工来源",0,"保留\n换行",false));
        var courses=store.courses().stream().filter(c->c.planId().equals("ROUND")).toList();var edges=store.prerequisites().stream().filter(e->e.planId().equals("ROUND")).toList();
        byte[] courseFile=csv.exportCourses("ROUND",false),edgeFile=csv.exportPrerequisites("ROUND",false);
        csv.importCourses("ROUND",new ByteArrayInputStream(courseFile),true);csv.importPrerequisites("ROUND",new ByteArrayInputStream(edgeFile));
        assertThat(store.courses().stream().filter(c->c.planId().equals("ROUND")).toList()).isEqualTo(courses);
        assertThat(store.prerequisites().stream().filter(e->e.planId().equals("ROUND")).toList()).isEqualTo(edges);
    }
}
