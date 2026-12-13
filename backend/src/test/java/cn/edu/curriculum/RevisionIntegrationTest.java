package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static cn.edu.curriculum.Revision.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest @AutoConfigureMockMvc @ActiveProfiles("test") @Transactional
class RevisionIntegrationTest {
    @Autowired Store store;
    @Autowired RevisionService revisions;
    @Autowired ObjectMapper mapper;
    @Autowired MockMvc mvc;

    @Test
    void draftsKeepTheirBaselineAndFinalizationFreezesTheReport() throws Exception {
        String plan = "REVISION-TEST";
        store.insertPlan(new Plan(plan, "校验基线", "测试专业", "原版", "", BigDecimal.ZERO, ""));
        Course first = course(plan, "REV-A", "基础课", "1");
        Course second = course(plan, "REV-B", "进阶课", "2");
        Course retired = course(plan, "REV-C", "删除课", "4");
        List.of(first, second, retired).forEach(store::insertCourse);
        Prerequisite required = new Prerequisite("REV-P", plan, first.id(), second.id(), first.name(),
                second.name(), "测试方案", 1, "", true);
        Prerequisite unbound = new Prerequisite("REV-U", plan, null, second.id(), "待确认课程",
                second.name(), "测试方案", 1, "", true);
        store.savePrerequisite(required);
        store.savePrerequisite(unbound);

        Detail created = result(post("/api/revisions"), new Create("修订 <版本>", plan, null));
        String url = "/api/revisions/" + created.entry().id();
        assertThat(created.review().courses()).isEmpty();
        mvc.perform(post("/api/revisions").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(new Create("下一轮", null, created.entry().id()))))
                .andExpect(status().isBadRequest());

        Course added = course(plan, "REV-D", "新增课", "3");
        Course premature = course(plan, second.id(), second.name(), "1");
        Detail invalid = result(put(url), new Save(1, new Draft(List.of(first, premature, added),
                List.of(required, unbound), List.of(), true)));
        assertThat(invalid.review().blockers()).extracting(Conflict::kind).containsExactly("ORDER");
        mvc.perform(post(url + "/finalize").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(new Finalize(2, true)))).andExpect(status().isBadRequest());
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(new Save(1, invalid.draft())))).andExpect(status().isConflict());

        Detail missing = result(put(url), new Save(2, new Draft(List.of(second, added),
                List.of(required, unbound), List.of(), true)));
        assertThat(missing.review().blockers()).extracting(Conflict::kind).containsExactly("MISSING_COURSE");

        Course moved = course(plan, second.id(), second.name(), "3");
        var updatedEdge = new Prerequisite(required.id(), plan, added.id(), second.id(), added.name(),
                second.name(), required.source(), required.sourcePage(), "", false);
        Detail corrected = result(put(url), new Save(3, new Draft(List.of(first, moved, added),
                List.of(updatedEdge, unbound), List.of(), true)));
        assertThat(corrected.review().blockers()).isEmpty();
        assertThat(corrected.review().courses()).extracting(ItemChange::status).containsExactly("CHANGED", "REMOVED", "ADDED");
        assertThat(corrected.review().prerequisites()).extracting(ItemChange::id).containsExactly(required.id());
        assertThat(store.courses().stream().filter(c -> c.planId().equals(plan)).map(Course::id))
                .containsExactly(first.id(), second.id(), retired.id());
        store.updateCourse(course(plan, second.id(), "后续修改源课程", "8"));

        mvc.perform(post(url + "/finalize").contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(new Finalize(4, false)))).andExpect(status().isBadRequest());
        Detail finished = result(post(url + "/finalize"), new Finalize(4, true));
        assertThat(finished.entry().finalizedAt()).isNotBlank();
        assertThat(finished.review()).isEqualTo(corrected.review());
        mvc.perform(put(url).contentType(MediaType.APPLICATION_JSON)
                .content(mapper.writeValueAsBytes(new Save(5, corrected.draft())))).andExpect(status().isConflict());
        String report = mvc.perform(get(url + "/report")).andExpect(status().isOk())
                .andExpect(header().string("Content-Disposition", "attachment; filename=\"curriculum-revision.html\""))
                .andReturn().getResponse().getContentAsString();
        assertThat(report).contains("修订 &lt;版本&gt;", "已定版", "新增课", "删除课", "开课学期", "先修关系变更")
                .doesNotContain("后续修改源课程");
        Detail followUp = revisions.create(new Create("下一轮", null, finished.entry().id()));
        assertThat(followUp.baseline().data()).isEqualTo(finished.draft());
        assertThat(followUp.review().courses()).isEmpty();
    }

    private Detail result(MockHttpServletRequestBuilder request, Object body) throws Exception {
        byte[] response = mvc.perform(request.contentType(MediaType.APPLICATION_JSON).content(mapper.writeValueAsBytes(body)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        return mapper.readValue(response, Detail.class);
    }

    private static Course course(String plan, String id, String name, String semester) {
        return new Course(id, plan, "", name, BigDecimal.valueOf(2), semester, "FIRST", "REQUIRED", "",
                true, null, "测试方案", 1, "");
    }
}
