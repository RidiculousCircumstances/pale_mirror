import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.tree.*;
import com.sun.source.util.*;
class Inspect extends TreeScanner<Void,Void>{
 CompilationUnitTree u; SourcePositions pos;
 public Void visitMethod(MethodTree t,Void v){
 var a=t.getModifiers().getAnnotations().stream().map(z->z.getAnnotationType().toString().replaceAll("^.*\\.","")).filter(z->Set.of("Test","ParameterizedTest","RepeatedTest","TestTemplate","TestFactory","GameTest","GameTestGenerator").contains(z)).findFirst().orElse("-");
 long b=pos.getStartPosition(u,t),e=pos.getEndPosition(u,t);
 var calls=new TreeScanner<Void,Void>(){
 Set<String> names=new TreeSet<>();
 boolean deref=false;
 public Void visitMethodInvocation(MethodInvocationTree a,Void x){
 var sel=a.getMethodSelect();
 if(sel instanceof IdentifierTree i)names.add(i.getName().toString());
 return super.visitMethodInvocation(a,x);}
 public Void visitMemberSelect(MemberSelectTree a,Void x){
 if(a.getExpression() instanceof MethodInvocationTree i && i.getMethodSelect().toString().endsWith("humanPopulation().resident")) deref=true;
 return super.visitMemberSelect(a,x);}
 };
 calls.scan(t.getBody(),null);
 if(b>=0&&e>b&&t.getBody()!=null)System.out.println(u.getSourceFile().getName()+"\t"+u.getLineMap().getLineNumber(b)+"\t"+u.getLineMap().getLineNumber(e-1)+"\t"+a+"\t"+t.getName()+"\t"+calls.deref+"\t"+String.join(",",calls.names)+"\t"+Base64.getEncoder().encodeToString(t.getBody().toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)));
 return super.visitMethod(t,v);}
 public static void main(String[]args)throws Exception{
 var c=ToolProvider.getSystemJavaCompiler();
 var f=c.getStandardFileManager(null,null,null);
 var paths=Files.readAllLines(Path.of("list.txt"));
 for(int i=0;i<paths.size();i+=100){
 var task=(JavacTask)c.getTask(null,f,null,List.of("-proc:none"),null,f.getJavaFileObjectsFromStrings(paths.subList(i,Math.min(i+100,paths.size()))));
 var s=new Inspect();s.pos=Trees.instance(task).getSourcePositions();
 for(var unit:task.parse()){s.u=unit;s.scan(unit,null);}
 }}}
