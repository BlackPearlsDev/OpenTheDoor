package openthedoor.cli;

import java.nio.file.*;
import java.util.*;
import java.io.PrintStream;
import com.google.gson.Gson;
import openthedoor.inspection.ObservationPlan;
import openthedoor.inspection.binary.BinaryTools;
import openthedoor.scan.*;
import openthedoor.storage.*;
import openthedoor.lab.*;
import openthedoor.scenario.*;
import openthedoor.storage.InspectionService.*;

/** Explicit private output. Never execute an input, launch an adapter or echo an exception containing a secret. */
public final class InspectionCommands {
    private static final Gson JSON=new Gson();
    private InspectionCommands(){}
    public static void run(String[] args){run(args,System.out);}
    static void run(String[] args,PrintStream out){
        try{
            if(args.length==4&&args[1].equals("plan")&&args[3].equals("--private")){
                var input=local(args[2]);
                var analysis=new UniversalAnalyzer().analyze(input,Analysis.Options.DEFAULT,n->{});
                var plan=ObservationPlan.from(analysis);
                out.println(JSON.toJson(Map.of("android",plan.android(),"limited",plan.limited(),
                    "method",plan.android()?"ANDROID":plan.choices().isEmpty()?"VERIFY":plan.choices().getFirst().method(false),
                    "choices",plan.choices().stream().limit(500).toList(),"total",plan.choices().size())));
                return;
            }
            if(args.length<4)throw new IllegalArgumentException();
            Path root=local(args[1]);
            String cmd=args[3];
            if(!Files.isDirectory(root.resolve("projects"),LinkOption.NOFOLLOW_LINKS)
                ||!UUID.fromString(args[2]).toString().equals(args[2]))throw new IllegalArgumentException();
            int count=switch(cmd){
                case "demo","list" -> 4;
                case "codex" -> 5;
                case "server-demo","server-list","lab-demo","profiles","notes","groups","comparisons" -> 5;
                case "lab-import","server-import" -> 6;
                case "server-test","server-validate" -> 7;
                case "server-run" -> 8;
                case "server-export" -> 9;
                case "lab-test","lab-apply","lab-add","lab-export" -> 8;
                case "bytes","read","group" -> 6;
                case "decode","inflate","follow","members","add","raw" -> 7;
                case "compare","annotate" -> 8;
                case "framing" -> 9;
                case "search" -> 10;
                default -> throw new IllegalArgumentException();
            };
            if(count!=args.length || count>4&&!cmd.equals("codex")&&!args[count-1].equals(cmd.equals("raw")?"--raw":"--private"))
                throw new IllegalArgumentException();
            try(var store=new ProjectStore(root)){
                var project=store.open(args[2]);
                var svc=new InspectionService(store,project);
                var book=new InspectionBook(svc);
                switch(cmd){
                    case "demo" -> out.println("C/"+svc.demo().id());
                    case "list" -> {
                        for(var item:svc.sources()){
                            var s=item.source();
                            if(s.id().matches("[a-f0-9-]{1,40}"))out.println((s.capture()?"C/":"L/")+s.id()+" "+item.count());
                        }
                    }
                    case "codex" -> ShareArchive.codexV8(store,project,local(args[4]));
                    case "server-demo","server-list","server-test","server-validate","server-run","server-import","server-export" -> {
                        var db=new ServerStore(store,project);
                        if(cmd.equals("server-demo"))out.println(db.create(ScenarioKit.template("DEMO")).id());
                        else if(cmd.equals("server-list"))for(var s:db.servers(false))
                            out.println(JSON.toJson(Map.of("id",s.id(),"version",s.version(),"name",s.name())));
                        else if(cmd.equals("server-import"))out.println(db.create(ServerFiles.copy(local(args[4]))).id());
                        else{
                            var s=db.get(args[4],Integer.parseInt(args[5]));
                            switch(cmd){
                                case "server-validate" -> out.println(JSON.toJson(ScenarioEngine.validate(s)));
                                case "server-test" -> out.println(JSON.toJson(ServerRuntime.test(db,s,()->false)));
                                case "server-run" -> ScenarioRunner.serve(store,project,s,Integer.parseInt(args[6]),out);
                                case "server-export" -> ServerFiles.write(local(args[7]),args[6],s);
                            }
                        }
                    }
                    case "lab-demo" -> out.println(new LabService(store,project).installDemo().id());
                    case "profiles" -> out.println(JSON.toJson(new LabService(store,project).db.profiles(false)));
                    case "lab-import" -> out.println(LabFiles.importNew(new LabService(store,project),local(args[4])).id());
                    case "lab-add" -> {
                        var lab=new LabService(store,project);
                        var sample=lab.selection(slice(svc,args[5]),()->false);
                        out.println(lab.db.add(args[4],new Protocol.Sample(0,sample.name(),args[6],sample.sequence(),
                                sample.direction(),sample.at(),sample.integrity(),sample.anchor(),null)).id());
                    }
                    case "lab-test","lab-apply","lab-export" -> {
                        var lab=new LabService(store,project);
                        var p=lab.db.get(args[4],Integer.parseInt(args[5]));
                        if(cmd.equals("lab-test")){
                            var run=new LabWorkbench(lab).run(p,Integer.parseInt(args[6]),lab.db.samples(p.id()),
                                    "CLI","",()->false,n->{});
                            out.println(JSON.toJson(run.report()));
                        }else if(cmd.equals("lab-export"))LabFiles.write(local(args[6]),"JSON",p,List.of());
                        else{
                            var sample=lab.selection(slice(svc,args[6]),()->false);
                            var trial=LabService.decode(p,"",sample.direction(),lab.bytes(sample,()->false),sample.integrity(),()->false);
                            out.println(JSON.toJson(Map.of("proof",sample.anchor(),"status",trial.status(),"integrity",trial.integrity(),
                                "remaining",trial.remaining(),"messages",trial.messages().stream().map(m->
                                    Map.of("offset",m.offset(),"body",m.bodyOffset(),"decoded",m.decoded())).toList())));
                        }
                    }
                    case "notes" -> out.println(JSON.toJson(book.notes()));
                    case "groups" -> out.println(JSON.toJson(book.groups()));
                    case "comparisons" -> out.println(JSON.toJson(book.saved()));
                    case "group" -> out.println(book.group(0,args[4],""));
                    case "members" -> {
                        long id=Long.parseLong(args[4]);
                        if("stats".equals(args[5]))out.println(JSON.toJson(book.analyze(id,()->false)));
                        else if("list".equals(args[5]))out.println(JSON.toJson(book.members(id)));
                        else throw new IllegalArgumentException();
                    }
                    case "add" -> book.add(Long.parseLong(args[4]),List.of(slice(svc,args[5])),()->false);
                    case "follow" -> {
                        try(var flow=svc.follow(source(args[4]),Long.parseLong(args[5]),()->false,n->{})){
                            for(boolean rev:List.of(false,true))
                                out.println(JSON.toJson(Map.of("reverse",rev,"summary",flow.summary(rev),"firstRanges",flow.ranges(rev,0,100))));
                        }
                    }
                    case "compare" -> {
                        if(!Set.of("ALIGN","POSITION").contains(args[6]))throw new IllegalArgumentException();
                        var a=book.anchor(slice(svc,args[4]),()->false);
                        var b=book.anchor(slice(svc,args[5]),()->false);
                        out.println(book.compare(a,b,args[6].equals("ALIGN"),()->false).diff().report());
                    }
                    case "search" -> {
                        var s=source(args[4]);
                        var engine=new InspectionSearch(svc,args[7],args[8],500);
                        long flow=Long.parseLong(args[5]);
                        var result=switch(args[6]){
                            case "P" -> engine.packets(s,new InspectionSearch.Filter(flow,null,"","","","",0,Long.MAX_VALUE,
                                    Long.MIN_VALUE,Long.MAX_VALUE),()->false,n->{});
                            case "A","B" -> engine.stream(s,flow,args[6].equals("B"),"",()->false,n->{});
                            default -> throw new IllegalArgumentException();
                        };
                        out.println(JSON.toJson(result));
                    }
                    case "annotate" -> out.println(book.annotate(slice(svc,args[4]),args[5],"CLI",args[6],"UNKNOWN"));
                    default -> {
                        var s=slice(svc,args[4]);
                        var data=svc.bytes(s,()->false);
                        switch(cmd){
                            case "raw" -> Files.write(local(args[5]),data,StandardOpenOption.CREATE_NEW);
                            case "bytes" -> out.println(HexFormat.ofDelimiter(" ").formatHex(data));
                            case "read" -> out.println(JSON.toJson(BinaryTools.read(data)));
                            case "decode" -> {
                                var d=BinaryTools.decode(data,args[5]);
                                svc.record(s,d.format(),d.status());
                                out.println(JSON.toJson(d));
                            }
                            case "inflate" -> out.println(JSON.toJson(BinaryTools.inflate(data,args[5],0,()->false)));
                            case "framing" -> {
                                var f=BinaryTools.frame(data,args[5],Integer.parseInt(args[6]),args[7]);
                                svc.record(s,"FRAME/"+f.kind(),f.status());out.println(JSON.toJson(f));
                            }
                            default -> throw new IllegalArgumentException();
                        }
                    }
                }
            }
        }catch(Exception|LinkageError failure){
            throw new IllegalArgumentException("Inspection unavailable. Check arguments, local files, project state and byte availability.");
        }
    }
    private static Path local(String value){
        Path path=Path.of(value).toAbsolutePath().normalize();
        if(value.isBlank()||path.toString().startsWith("\\\\")||path.toString().startsWith("//"))
            throw new IllegalArgumentException();
        return path;
    }
    private static Source source(String id){
        if(!id.matches("C/[0-9]{1,19}|L/[a-f0-9-]{36}"))throw new IllegalArgumentException();
        return new Source(id.startsWith("C/"),id.substring(2));
    }
    /** C/id/P/sequence/offset/size or L/id/A/flow/offset/size. */
    private static Slice slice(InspectionService svc,String spec){
        var items=spec.split("/",-1);
        if(items.length!=6||!Set.of("P","A","B").contains(items[2]))throw new IllegalArgumentException();
        var s=source(items[0]+"/"+items[1]);
        long key=Long.parseLong(items[3]),at=Long.parseLong(items[4]);
        int size=Integer.parseInt(items[5]);
        if(!items[2].equals("P"))return new Slice(s,0,key,items[2].equals("B"),true,at,size);
        var e=svc.entry(s,key);
        return new Slice(s,key,e.flow(),e.reverse(),false,at,size);
    }
}
