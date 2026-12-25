import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import com.sun.source.tree.*;
import com.sun.source.util.*;
class Scan extends TreeScanner<Void,Void>{
 CompilationUnitTree u; SourcePositions pos; int cc,mental,depth,max,writes; String path;
 Set<String> uses,fields; Map<String,Set<String>> members;
 public Void visitClass(ClassTree t,Void v){
  var f=fields;var m=members; fields=new HashSet<>(); members=new HashMap<>();
  for(var x:t.getMembers())if(x instanceof VariableTree y)fields.add(y.getName().toString());
  super.visitClass(t,v);fields=f;members=m;return null;
 }
 public Void visitIdentifier(IdentifierTree t,Void v){if(uses!=null&&fields.contains(t.getName().toString()))uses.add(t.getName().toString());return null;}
 public Void visitMemberSelect(MemberSelectTree t,Void v){if(uses!=null&&t.getExpression().toString().equals("this"))uses.add(t.getIdentifier().toString());return super.visitMemberSelect(t,v);}
 public Void scan(Tree t,Void v){
  if(t==null)return null;
  boolean nest=switch(t.getKind()){case IF,FOR_LOOP,ENHANCED_FOR_LOOP,WHILE_LOOP,DO_WHILE_LOOP,CATCH,CONDITIONAL_EXPRESSION,SWITCH,SWITCH_EXPRESSION,LAMBDA_EXPRESSION ->true;default->false;};
  if(nest){if(t.getKind()!=Tree.Kind.LAMBDA_EXPRESSION)mental+=1+depth;max=Math.max(max,++depth);}
  switch(t.getKind()){
   case ASSIGNMENT,PLUS_ASSIGNMENT,MINUS_ASSIGNMENT,MULTIPLY_ASSIGNMENT,DIVIDE_ASSIGNMENT,REMAINDER_ASSIGNMENT,AND_ASSIGNMENT,OR_ASSIGNMENT,XOR_ASSIGNMENT,LEFT_SHIFT_ASSIGNMENT,RIGHT_SHIFT_ASSIGNMENT,UNSIGNED_RIGHT_SHIFT_ASSIGNMENT,PREFIX_INCREMENT,POSTFIX_INCREMENT,PREFIX_DECREMENT,POSTFIX_DECREMENT -> writes++;
   case IF,FOR_LOOP,ENHANCED_FOR_LOOP,WHILE_LOOP,DO_WHILE_LOOP,CATCH,CONDITIONAL_EXPRESSION ->cc++;
   case CASE -> {if(!((CaseTree)t).getExpressions().isEmpty())cc++;}
   case CONDITIONAL_AND,CONDITIONAL_OR ->{cc++;mental++;}
   default ->{}
  }
  super.scan(t,v);if(nest)depth--;return null;
 }
 public Void visitMethod(MethodTree t,Void v){
  if(t.getBody()==null)return null;
  int a=cc,b=mental,c=depth,d=max,e=writes;writes=0;var old=uses;uses=new TreeSet<>();cc=1;mental=depth=max=0;
  scan(t.getBody(),v);var l=u.getLineMap();long start=l.getLineNumber(pos.getStartPosition(u,t)),end=l.getLineNumber(pos.getEndPosition(u,t));
  var normalized=t.getBody().toString();
  System.out.println(String.join("\t",path,""+start,""+end,t.getName().toString(),""+cc,""+mental,""+max,""+t.getParameters().size(),String.join(",",uses),normalized.length()>=180?java.util.UUID.nameUUIDFromBytes(normalized.getBytes()).toString():"",""+writes));
  cc=a;mental=b;depth=c;max=d;writes=e;uses=old;return null;
 }
 public static void main(String[] args)throws Exception{
  var compiler=ToolProvider.getSystemJavaCompiler(); var files=Files.readAllLines(Path.of(args[0]));
  System.out.println("path\tstart\tend\tname\tcc\tburden\tnesting\tparams\tfield_names\tbody\twrites");
  try(var fm=compiler.getStandardFileManager(null,null,null)){
   for(int i=0;i<files.size();i+=200){
    var task=(JavacTask)compiler.getTask(null,fm,null,List.of("-proc:none"),null,fm.getJavaFileObjectsFromStrings(files.subList(i,Math.min(i+200,files.size()))));
    var s=new Scan();s.pos=Trees.instance(task).getSourcePositions();
    for(var unit:task.parse()){s.u=unit;s.path=unit.getSourceFile().getName();s.scan(unit,null);}
   }
  }
 }
}
