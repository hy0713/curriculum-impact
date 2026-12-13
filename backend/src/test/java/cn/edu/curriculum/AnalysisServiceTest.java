package cn.edu.curriculum;

import static cn.edu.curriculum.Model.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;

class AnalysisServiceTest {
    Store store;
    CatalogService catalog;
    AnalysisService service;
    @BeforeEach void setup(){store=mock(Store.class);catalog=mock(CatalogService.class);service=new AnalysisService(store,catalog);}
    static Course c(String id,String plan,String name,String sem,String period,String group,String credits){return new Course(id,plan,"CODE-"+id,name,new BigDecimal(credits),sem,period,group,"",true,null,"人工测试",1,"");}
    static Prerequisite e(String id,String plan,String from,String to){return new Prerequisite(id,plan,from,to,from==null?"未绑定名称":from,to,"人工测试",1,"",true);}
    static Workspace w(List<Course> courses,List<Prerequisite> edges,List<Mapping> mappings){return new Workspace(List.of(),courses,edges,mappings);}
    @Test void halfSemesterSequenceAndStrictMode(){
        Course a=c("a","o","A","1","FIRST","REQUIRED","2"),b=c("b","o","B","1","SECOND","REQUIRED","3");
        assertThat(AnalysisService.order(a,b,true)).isEqualTo("OK");assertThat(AnalysisService.order(a,b,false)).isEqualTo("ERROR");
        assertThat(AnalysisService.order(b,a,true)).isEqualTo("ERROR");
    }
    @Test void unknownSameSemesterAndOverlappingRangeNeedReview(){
        assertThat(AnalysisService.order(c("a","o","A","1","UNKNOWN","REQUIRED","2"),c("b","o","B","1","SECOND","REQUIRED","2"),true)).isEqualTo("REVIEW");
        assertThat(AnalysisService.order(c("a","o","A","2-5","FIRST","REQUIRED","2"),c("b","o","B","4","SECOND","REQUIRED","2"),true)).isEqualTo("REVIEW");
        assertThat(AnalysisService.semesters("2-5")).containsExactly(2,3,4,5);
        assertThat(AnalysisService.semesters("1/2")).containsExactly(1,2);
    }
    @Test void unresolvedRelationIsNotUsedAsAnInventedEdge(){
        var a=c("a","o","A","4","FIRST","REQUIRED","2");var b=c("b","o","B","2","FIRST","REQUIRED","2");
        assertThat(service.conflicts(w(List.of(a,b),List.of(e("x","o",null,"b")),List.of()),"o",true)).isEmpty();
    }
    @Test void candidateWithSameCodeDifferentNameRequiresReview(){
        var old=c("a","o","数据挖掘实践项目","6","SECOND","ELECTIVE","2");
        var next=new Course("b","n",old.code(),"数据挖掘与应用",new BigDecimal("3"),"4","SECOND","DIR_1","",true,null,"",1,"");
        when(store.workspace()).thenReturn(w(List.of(old,next),List.of(),List.of()));
        assertThat(service.candidates("o","n")).singleElement().satisfies(x->assertThat(x.confidence()).isEqualTo("REVIEW"));
        assertThat(service.changes(store.workspace(),"o","n")).allSatisfy(x->assertThat(x.status()).isEqualTo("PENDING"));
    }
    @Test void confirmedRenameCreditAndScheduleChangesAreIndependent(){
        var old=c("a","o","旧名","2","FIRST","REQUIRED","2");var next=c("b","n","新名","3","SECOND","REQUIRED","3");
        var result=service.changes(w(List.of(old,next),List.of(),List.of(new Mapping("m","o","n","a","b","核对更名"))),"o","n");
        assertThat(result).singleElement().satisfies(x->{assertThat(x.status()).isEqualTo("CHANGED");assertThat(x.changes()).contains("名称调整","学分调整","开课时间调整");});
    }
    @Test void additionAndRemovalRequireExplicitOneSidedConfirmation(){
        var old=c("a","o","旧课","2","FIRST","REQUIRED","2");var next=c("b","n","新课","3","SECOND","REQUIRED","3");
        var result=service.changes(w(List.of(old,next),List.of(),List.of(new Mapping("m1","o","n","a",null,"确认删除"),new Mapping("m2","o","n",null,"b","确认新增"))),"o","n");
        assertThat(result).extracting(Change::status).containsExactly("REMOVED","ADDED");
    }
    @Test void unreportedTimePeriodIsRecordedSeparatelyFromScheduleChanges() {
        var old = c("a", "o", "A", "2", "FIRST", "REQUIRED", "2");
        var next = c("b", "n", "A", "2", "UNKNOWN", "REQUIRED", "2");
        var result = service.changes(w(List.of(old, next), List.of(),
                List.of(new Mapping("m", "o", "n", "a", "b", "确认对应"))), "o", "n");
        assertThat(result).singleElement().satisfies(change -> assertThat(change.changes())
                .contains("行课时间段标注变化").doesNotContain("开课时间调整"));
    }
    @Test void bfsDeduplicatesDiamondAndTerminatesOnCycle(){
        var a=c("a","o","A","1","FIRST","REQUIRED","2");var b=c("b","o","B","2","FIRST","REQUIRED","2");var c=c("c","o","C","2","FIRST","REQUIRED","2");var d=c("d","o","D","3","FIRST","REQUIRED","2");
        var data=w(List.of(a,b,c,d),List.of(e("ab","o","a","b"),e("ac","o","a","c"),e("bd","o","b","d"),e("cd","o","c","d"),e("da","o","d","a")),List.of());
        var result=service.traverse(data,a,true,new Change("x","CHANGED",a,a,List.of("开课时间调整"),""));
        assertThat(result).extracting(ImpactNode::courseId).containsExactly("b","c","d");
        assertThat(result.get(2).pathIds()).containsExactly("a","b","d");
        assertThat(service.conflicts(data,"o",true)).anyMatch(x->x.kind().equals("CYCLE"));
    }
    @Test void deletedCourseUsesOldGraphAndCreditOnlyChangeDoesNotClaimConflict(){
        var a=c("a","o","A","1","FIRST","REQUIRED","2");var b=c("b","o","B","2","FIRST","REQUIRED","2");
        var data=w(List.of(a,b),List.of(e("ab","o","a","b")),List.of(new Mapping("m","o","n","a",null,"删除")));
        when(store.workspace()).thenReturn(data);when(catalog.course("a")).thenReturn(a);
        when(catalog.plan("o")).thenReturn(new Plan("o","旧版","测试专业","旧版","",BigDecimal.ZERO,""));
        when(catalog.plan("n")).thenReturn(new Plan("n","新版","测试专业","新版","",BigDecimal.ZERO,""));
        var r=new AnalysisRequest("o","n",List.of(),List.of(),Map.of(),true);
        assertThat(service.impact(r,"a").oldImpact()).singleElement().satisfies(x->assertThat(x.reason()).contains("删除"));
        assertThat(service.impact(r,"a").newImpact()).isEmpty();
        assertThat(service.traverse(data,a,true,new Change("x","CHANGED",a,a,List.of("学分调整"),""))).singleElement().satisfies(x->{assertThat(x.orderConflict()).isFalse();assertThat(x.reason()).contains("不能证明");});
    }
    @Test void creditsRespectSelectionExclusionRangesAndGraduationAttribution(){
        var required=c("r","o","必修","1","FIRST","REQUIRED","3");var optional=c("e","o","选修","2","FIRST","ELECTIVE","2");
        var range=c("x","o","区间","2-5","UNKNOWN","REQUIRED","1");
        var thesis=new Course("t","o","","毕业设计",new BigDecimal("14"),"7-8","UNKNOWN","REQUIRED","",true,8,"",1,"");
        var excluded=new Course("z","o","","综合",BigDecimal.ONE,"1","UNKNOWN","REQUIRED","",false,null,"",1,"");
        var data=w(List.of(required,optional,range,thesis,excluded),List.of(),List.of());
        var initial=service.credits(data,"o",List.of(),Map.of());
        assertThat(initial.total()).isEqualByComparingTo("17");assertThat(initial.unallocatedIds()).containsExactly("x");assertThat(initial.excludedIds()).containsExactly("z");
        var chosen=service.credits(data,"o",List.of("e"),Map.of("x",4));
        assertThat(chosen.total()).isEqualByComparingTo("20");assertThat(chosen.semesters().get(7).credits()).isEqualByComparingTo("14");
        assertThatThrownBy(()->service.credits(data,"o",List.of("other-version-course"),Map.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(()->service.credits(data,"o",List.of(),Map.of("x",8))).hasMessageContaining("范围");
    }
    @Test void clearingAnOverrideRestoresDefaultGraduationCreditAttribution(){
        var thesis=new Course("t","o","","毕业设计",new BigDecimal("14"),"7-8","UNKNOWN","REQUIRED","",true,8,"",1,"");
        var data=w(List.of(thesis),List.of(),List.of());Map<String,Integer> cleared=new HashMap<>();cleared.put("t",null);
        var result=service.credits(data,"o",List.of(),cleared);
        assertThat(result.unallocatedIds()).isEmpty();assertThat(result.semesters().get(7).credits()).isEqualByComparingTo("14");
        assertThat(service.credits(data,"o",List.of(),Map.of("t",7)).semesters().get(6).credits()).isEqualByComparingTo("14");
    }
}
