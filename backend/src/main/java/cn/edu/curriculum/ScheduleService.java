package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public record ScheduleService(Store store, JdbcTemplate jdbc, ObjectMapper mapper, TimetableService timetable) {
  Trial trial(ScheduleRequest r) {
    CatalogService.require(r != null, "请提供试调设置");
    return new Trial(store.slice(r.planId(), null), r, timetable);
  }

  public SchedulePreview preview(ScheduleRequest r) {
    CatalogService.require(r != null, "请提供试调设置");
    var source = store.slice(r.planId(), null);
    return new Trial(source, r, timetable).preview(true, store.planVersion(source));
  }

  public List<Scenario> scenarios() {
    return jdbc.query("SELECT * FROM schedule_scenario ORDER BY created_at DESC", (r, n) ->
      new Scenario(r.getString("id"), r.getString("name"), r.getString("plan_id"), r.getString("payload"), r.getString("created_at"))
    );
  }

  public Scenario save(SaveScenario input) throws JsonProcessingException {
    CatalogService.require(input.name() != null && !input.name().isBlank() && input.name().length() <= 200, "请填写不超过200字的试调方案名称");
    trial(input.request());
    Scenario s = new Scenario(
      Store.id("S"),
      input.name().trim(),
      input.request().planId(),
      mapper.writeValueAsString(input.request()),
      LocalDateTime.now().toString()
    );
    jdbc.update("INSERT INTO schedule_scenario VALUES (?,?,?,?,?)", s.id(), s.name(), s.planId(), s.payload(), s.createdAt());
    return s;
  }

  public void delete(String id) {
    jdbc.update("DELETE FROM schedule_scenario WHERE id=?", id);
  }
}
