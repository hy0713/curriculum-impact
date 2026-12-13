package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.Test;

class GraphPropertyTest {
    @Test void randomDirectedGraphsAgreeWithIndependentAllPairsShortestPaths(){
        var service=new AnalysisService(null,null);Random random=new Random(20261104);int n=7,inf=1000;
        for(int trial=0;trial<50;trial++){
            List<Course> courses=new ArrayList<>();List<Prerequisite> edges=new ArrayList<>();int[][] distance=new int[n][n];
            for(int i=0;i<n;i++){Arrays.fill(distance[i],inf);distance[i][i]=0;courses.add(new Course("N"+i,"TEST","","课程"+i,BigDecimal.ONE,String.valueOf(random.nextInt(8)+1),"FIRST","REQUIRED","",true,null,"测试",0,""));}
            for(int i=0;i<n;i++)for(int j=0;j<n;j++)if(i!=j&&(trial%2==0||i<j)&&random.nextDouble()<0.25){boolean enabled=random.nextBoolean();edges.add(new Prerequisite("E"+i+"_"+j,"TEST","N"+i,"N"+j,"","","随机图",0,"",enabled));if(enabled)distance[i][j]=1;}
            for(int k=0;k<n;k++)for(int i=0;i<n;i++)for(int j=0;j<n;j++)distance[i][j]=Math.min(distance[i][j],distance[i][k]+distance[k][j]);
            Workspace w=new Workspace(List.of(),courses,edges,List.of());
            for(int root=0;root<n;root++){
                var c=courses.get(root);var actual=service.traverse(w,c,true,new Change("test","CHANGED",c,c,List.of("开课时间调整"),""));
                Map<String,Integer> expected=new HashMap<>();for(int target=0;target<n;target++)if(target!=root&&distance[root][target]<inf)expected.put("N"+target,distance[root][target]);
                assertThat(actual).hasSize(expected.size());for(var item:actual){assertThat(item.distance()).isEqualTo(expected.get(item.courseId()));assertThat(item.pathIds()).hasSize(item.distance()+1);assertThat(item.pathIds().get(0)).isEqualTo(c.id());for(int p=1;p<item.pathIds().size();p++){String from=item.pathIds().get(p-1),to=item.pathIds().get(p);assertThat(edges).anyMatch(e->e.enabled()&&e.fromId().equals(from)&&e.toId().equals(to));}}
            }
        }
    }
}
