import cn.edu.curriculum.AnalysisService;
import cn.edu.curriculum.Model.*;
import java.util.*;
import java.math.BigDecimal;

class GraphBench {
    public static void main(String[] args) {
        var analysis = new AnalysisService(null,null);
        List<Course> nodes = new ArrayList<>();
        List<Prerequisite> edges = new ArrayList<>();
        // Eight semesters, 50 courses each. Each depends on three courses in the previous term.
        for (int i=0; i<400; i++) {
            nodes.add(new Course(""+i,"p","","课程"+i,BigDecimal.ONE,""+(1+i/50),"FULL","REQUIRED","",true,null,"",0,""));
            if (i>=50) for (int step : List.of(0,1,7)) {
                int from = (i/50-1)*50+(i+step)%50;
                edges.add(new Prerequisite(from+"-"+i,"p",""+from,""+i,"","","",0,"",true));
            }
        }
        var graph = new Workspace(List.of(),nodes,edges,List.of());
        long[] elapsed = new long[15];
        for(int i=0;i<20;i++) {
            long t = System.nanoTime();
            if(!analysis.conflicts(graph,"p",true).isEmpty()) throw new AssertionError();
            if(i>=5) elapsed[i-5]=System.nanoTime()-t;
        }
        Arrays.sort(elapsed);
        System.out.println("400 courses, 1050 edges, median ms: "+elapsed[7]/1e6);
    }
}
