package openthedoor.lab;

import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.*;
import openthedoor.storage.InspectionService;
import static openthedoor.lab.Protocol.*;

/** Each test freezes a revision and a list of immutable evidence ids. No decoder-side writes. */
public final class LabWorkbench {
    private final LabService lab;
    public LabWorkbench(LabService lab){this.lab=lab;}
    public record Totals(int complete,int partial,int invalid,int ambiguous,long remaining,int failed){}
    public static Totals totals(Report r){
        int complete=0,partial=0,invalid=0,ambiguous=0,failed=0;
        long remaining=0;
        for(var o:r.outcomes()){
            complete+=o.complete();partial+=o.partial();invalid+=o.invalid();ambiguous+=o.ambiguous();
            remaining+=o.remaining();failed+=o.failed();
        }
        return new Totals(complete,partial,invalid,ambiguous,remaining,failed);
    }

    /** Per frame chronology. Only acquisition time is known, never artificial per-message timestamps. */
    public record Moment(String series,int order,long sample,String direction,long at,Long interval,
                         int offset,String message,int version,String status,String integrity){}
    public record Run(Report report,List<Moment> sequence,List<Moment> other){
        public Run {sequence=List.copyOf(sequence);other=List.copyOf(other);}
    }
    private static final class Timeline {
        final List<Moment> rows=new ArrayList<>();
        final Map<String,Moment> last=new HashMap<>();
        void append(Sample sample,Profile p,int offset,String name,String status){
            if(rows.size()>=65536)throw new IllegalArgumentException("SEQUENCE_LIMIT");
            String key=sample.sequence();
            Moment prev=last.get(key);
            Long interval=null;
            if(prev!=null&&prev.sample()!=sample.id()&&sample.at()>=0&&prev.at()>=0)interval=sample.at()-prev.at();
            var row=new Moment(key,prev==null?1:prev.order()+1,sample.id(),sample.direction(),sample.at(),
                    interval,offset,name,p.version(),status,sample.integrity());
            last.put(key,row);rows.add(row);
        }
    }

    /** A bounded private snapshot. Exact source data stays in its own archive. */
    private static Outcome inspect(Profile p,Sample s,byte[] data,String proof,Timeline timeline,BooleanSupplier cancel,int max){
        Trial trial;
        try{
            trial=data==null?new Trial("UNAVAILABLE",List.of(),s.length(),s.integrity()):
                    LabService.decode(p,"",s.direction(),data,s.integrity(),cancel);
        }catch(IllegalArgumentException ex){
            trial=new Trial("ERROR",List.of(),s.length(),s.integrity());
        }
        int success=0,partial=0,invalid=0,ambiguous=0,failed=0;
        long remaining=trial.remaining();
        var detail=new StringBuilder("v").append(p.version()).append(" · ").append(s.group()).append(" · ")
            .append(s.integrity()).append(" · ").append(trial.status()).append(" · frame +").append(trial.remaining()).append('\n');
        if(trial.messages().isEmpty()||trial.remaining()>0){
            if(Set.of("PARTIAL","INCOMPLETE","TRUNCATED").contains(trial.status()))partial++;
            else invalid++;
        }
        for(var m:trial.messages()){
            LabService.check(cancel);
            Decoded d=m.decoded();
            timeline.append(s,p,m.offset(),d.message(),d.status());
            switch(d.status()){
                case "SUCCESS"->success++;
                case "INCOMPLETE","PARTIAL"->partial++;
                case "AMBIGUOUS"->ambiguous++;
                default->invalid++;
            }
            remaining+=d.remaining();
            if(detail.length()<max){
                detail.append('@').append(m.offset()).append(" +").append(m.length()).append(" · ")
                    .append(d.status()).append(" · ").append(d.message()).append(" · ").append(d.consumed())
                    .append(" + ").append(d.remaining()).append(' ').append(d.candidates()).append(' ').append(d.issues()).append('\n');
                for(var stage:m.derived().stages())detail.append(" → ").append(stage.step().kind()).append(" · ")
                        .append(stage.version()).append(" · ").append(stage.status()).append('\n');
            }
            if(d.fields().isEmpty()&&d.status().equals("INVALID")&&m.derived().status().equals("SUCCESS"))failed+=d.issues().size();
            for(var v:d.fields()){
                if(!v.issue().isEmpty())failed++;
                if(detail.length()<max)detail.append("  +").append(v.offset()).append(" [").append(v.length()).append("] ")
                    .append(v.path()).append(' ').append(v.type()).append(" = ").append(v.value()).append("  ").append(v.issue()).append('\n');
            }
        }
        if(trial.messages().isEmpty()||trial.remaining()>0)
            timeline.append(s,p,s.length()-trial.remaining(),"",trial.status());
        return new Outcome(s.id(),trial.status(),success,partial,invalid,ambiguous,remaining,failed,proof,cap(detail,max));
    }
    private static String cap(StringBuilder s,int n){
        if(s.length()<=n)return s.toString();
        int end=Character.isHighSurrogate(s.charAt(n-1))?n-1:n;
        return s.substring(0,end)+"\n[… LIMIT …]";
    }
    public Run run(Profile profile,int other,List<Sample> selected,String hypothesis,String limits,
                   BooleanSupplier cancel,IntConsumer progress){
        if(selected.isEmpty()||selected.size()>256)throw new IllegalArgumentException("SAMPLES");
        long deadline=System.nanoTime()+120_000_000_000L;
        BooleanSupplier stop=()->cancel.getAsBoolean()||System.nanoTime()-deadline>=0;
        LabService.check(stop);
        Profile p=lab.db.get(profile.id(),profile.version());
        if(!p.equals(profile))throw new IllegalArgumentException("SAVE_FIRST");
        Profile old=other==0?null:lab.db.get(p.id(),other);
        var all=new HashMap<Long,Sample>();
        lab.db.samples(p.id()).forEach(s->all.put(s.id(),s));
        lab.db.archivedSamples(p.id()).forEach(s->all.put(s.id(),s));
        // Resolve by persistent id. Caller-provided labels and hashes cannot change the cohort.
        var ids=new ArrayList<>(selected.stream().map(Sample::id).distinct().toList());
        if(ids.size()!=selected.size()||!all.keySet().containsAll(ids))throw new IllegalArgumentException("SAMPLE_ID");
        // Stable acquisition order on ties. Missing timestamps never become invented intervals.
        ids.sort(Comparator.comparingLong(id->all.get(id).at()<0?Long.MAX_VALUE:all.get(id).at()));
        var design=new HashSet<String>();
        for(var s:all.values())if(s.group().equals("DEVELOPMENT"))
            design.add(s.anchor()!=null?s.anchor().proof():InspectionService.proof(s.fixture()));
        var independent=new HashSet<String>();
        var outputs=new ArrayList<Outcome>();
        var baselines=new ArrayList<Outcome>();
        var a=new Timeline();var b=new Timeline();
        var diff=new StringBuilder(old==null?"":compare(old,p));
        boolean fail=false,missing=false;
        int positives=0;
        for(long id:ids){
            LabService.check(stop);
            Sample s=all.get(id);
            byte[] data;
            try{data=lab.bytes(s,stop);}
            catch(CancellationException ex){throw ex;}
            catch(Exception unavailable){data=null;}
            String proof=data==null?"":InspectionService.proof(data);
            Outcome result=inspect(p,s,data,proof,a,stop,Math.min(60000,850000/ids.size()));
            outputs.add(result);
            if(old!=null){
                var baseline=inspect(old,s,data,proof,b,stop,Math.min(60000,145000/ids.size()));
                baselines.add(baseline);
                if(diff.length()<950000){
                    diff.append("\n#").append(id).append(" v").append(other).append(" → v").append(p.version())
                        .append(" · ").append(baseline.status()).append(" → ").append(result.status())
                        .append(" · +").append(baseline.remaining()).append(" → +").append(result.remaining()).append('\n')
                        .append(baseline.detail());
                }
            }
            boolean good=result.status().equals("SUCCESS");
            if(!Set.of("SUCCESS","PARTIAL","INVALID","INCOMPLETE").contains(result.status())||result.ambiguous()>0)missing=true;
            else if(s.group().equals("VALIDATION")||s.group().equals("DEVELOPMENT")){
                if(!good)fail=true;
                else{
                    positives++;
                    if(s.group().equals("VALIDATION")&&!design.contains(proof))independent.add(proof);
                }
            }else if(good)fail=true;
            progress.accept(outputs.size());
        }
        LabService.check(stop);
        String decision=fail?"REFUTED":missing||positives==0?"UNKNOWN":independent.size()>=2?"VALIDATED_ON_CORPUS":
                independent.size()==1&&positives>1?"LIKELY":"POSSIBLE";
        var report=new Report(0,p.id(),p.version(),other,System.currentTimeMillis(),LabService.ENGINE,decision,
                hypothesis,limits,p.author(),outputs,cap(diff,990000));
        return new Run(lab.db.record(report,baselines),a.rows,b.rows);
    }
    public Run replay(Report r,int version,BooleanSupplier stop,IntConsumer progress){
        var samples=new HashMap<Long,Sample>();
        lab.db.samples(r.profile()).forEach(s->samples.put(s.id(),s));
        lab.db.archivedSamples(r.profile()).forEach(s->samples.put(s.id(),s));
        return run(lab.db.get(r.profile(),version),version==r.version()?r.other():r.version(),
                r.outcomes().stream().map(o->Objects.requireNonNull(samples.get(o.sample()))).toList(),
                r.hypothesis(),r.limits(),stop,progress);
    }

    private static void structure(Map<String,String> out,String prefix,List<Field> fields){
        for(int i=0;i<fields.size();i++){
            Field f=fields.get(i);
            String key=prefix+"."+f.name();
            out.put(key,"#"+i+" "+f.type()+" @"+f.offset()+" +"+f.size()+" "+f.order()+" count="+f.count()+
                " ["+f.countFrom()+"] length="+f.lengthFrom()+" prefix="+f.prefix()+" end="+f.delimiter()+
                " if="+f.condition()+" const="+f.constant()+" min="+f.min()+" max="+f.max()+
                " "+new TreeMap<>(f.labels())+" "+f.description());
            structure(out,key,f.children());
        }
    }
    private static Map<String,String> flatten(Profile p){
        var out=new LinkedHashMap<String,String>();
        out.put("@transport",p.transport());out.put("@framing",p.framing().toString());
        out.put("@pipeline",p.pipeline().toString());
        for(var m:p.messages()){
            String key="/"+m.name().replace("\\","\\\\").replace(".","\\.");
            out.put(key,m.id()+" · "+m.direction());
            structure(out,key,m.fields());
        }
        return out;
    }
    public static String compare(Profile left,Profile right){
        var a=flatten(left);var b=flatten(right);
        var keys=new LinkedHashSet<>(a.keySet());keys.addAll(b.keySet());
        var text=new StringBuilder();
        for(String k:keys){
            if(Objects.equals(a.get(k),b.get(k)))continue;
            text.append(!a.containsKey(k)?"+ ":!b.containsKey(k)?"− ":"Δ ").append(k).append(' ')
                .append(a.getOrDefault(k,"∅")).append(" → ").append(b.getOrDefault(k,"∅")).append('\n');
            if(text.length()>480000)break;
        }
        return cap(text,480000);
    }
}
