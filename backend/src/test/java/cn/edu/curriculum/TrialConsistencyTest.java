package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;

class TrialConsistencyTest {
  private Course course(String id,int term) {
    return new Course(id,"P","",id,BigDecimal.ONE,String.valueOf(term),"FIRST",
      id.equals("B")?"ELECTIVE":"REQUIRED","",true,null,"",0,"");
  }

  private Prerequisite edge(String from,String to) {
    return new Prerequisite(from+to,"P",from,to,from,to,"",1,"",true);
  }

  private final Workspace base = new Workspace(
    List.of(new Plan("P","","","","",BigDecimal.ZERO,"")),
    List.of(course("A",1),course("B",2),course("C",3),course("D",4)),
    List.of(edge("A","B"),edge("B","C"),edge("C","D")),List.of());

  @Test void allPositionsAgreeWithFullPreviewIncludingOtherMovesAndReminders() {
    var existing = new ScheduleMove("C","4","SECOND");
    for (boolean halves : List.of(true,false)) {
      var request = new ScheduleRequest("P",List.of(existing),List.of("B"),Map.of(),halves);
      var incremental = new Trial(base,request,new TimetableService());
      for(int sem=1;sem<=8;sem++) for(String period:List.of("FIRST","SECOND","FULL","UNKNOWN")) {
        var move = new ScheduleMove("B",String.valueOf(sem),period);
        incremental.place(move);
        var input = new ScheduleRequest("P",List.of(existing,move),List.of("B"),Map.of(),halves);
        var full = new Trial(base,input,new TimetableService()).preview(true);
        var related = full.afterConflicts().stream().filter(c->"B".equals(c.fromId())||"B".equals(c.toId())).toList();
        assertThat(incremental.problems("B")).isEqualTo(related);
        assertThat(incremental.warnings()).isEqualTo(full.timeWarnings());
      }
    }
  }

  @Test void cycleDoesNotSpreadToDownstreamVertices() {
    var edges = new ArrayList<>(base.prerequisites());
    edges.add(edge("C","B"));
    var graph = new Dependencies(new Workspace(base.plans(),base.courses(),edges,List.of()),"P");
    assertThat(graph.cycles).extracting(Conflict::fromId).containsExactlyInAnyOrder("B","C");
  }
}
