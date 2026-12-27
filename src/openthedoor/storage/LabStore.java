package openthedoor.storage;

import java.sql.*;
import java.util.*;
import openthedoor.lab.ProfileJson;
import openthedoor.lab.Protocol.*;
import static java.nio.charset.StandardCharsets.UTF_8;
import static openthedoor.storage.Database.*;
import static openthedoor.storage.InspectionService.JSON;
import static openthedoor.storage.InspectionService.proof;

/** Private, project-local revisions. The laboratory never writes from a network event loop. */
public final class LabStore {
    private static final int MIB=1<<20;
    private static final Set<String> GROUPS=Set.of("DEVELOPMENT","VALIDATION","INCOMPATIBLE","COUNTEREXAMPLE");
    private static final Set<String> DECISIONS=Set.of("UNKNOWN","POSSIBLE","LIKELY","VALIDATED_ON_CORPUS","REFUTED");
    private static final Set<String> SCOPES=Set.of("PROJECT","SESSION","FLOW","LISTENER","CLIENT");
    private final ProjectStore store;
    private final Project project;

    public LabStore(ProjectStore store,Project project) {
        this.store=store;
        this.project=project;
    }

    private static void require(boolean valid,String code) {
        if(!valid)throw new IllegalArgumentException(code);
    }
    private static void active(Connection db,String id)throws SQLException{
        require(number(db,"SELECT count(*) FROM lab_profiles WHERE id=? AND archived=0",id)==1,"LAB_INACTIVE");
    }

    static Profile read(ResultSet row)throws SQLException{
        Profile profile=ProfileJson.parse(row.getString("definition"));
        require(profile.id().equals(row.getString("profile"))&&profile.version()==row.getInt("version"),"LAB_REVISION");
        return profile;
    }

    public List<Profile> profiles(boolean archived){
        return store.query(project,db->rows(db,"""
            SELECT v.* FROM lab_profiles p JOIN lab_versions v ON p.id=v.profile
            WHERE p.archived=? AND v.version=(SELECT max(version) FROM lab_versions WHERE profile=p.id)
            ORDER BY v.created DESC,v.profile""",LabStore::read,archived?1:0));
    }
    public List<Profile> versions(String id) {
        return store.query(project,db->rows(db,"SELECT * FROM lab_versions WHERE profile=? ORDER BY version DESC",LabStore::read,id));
    }
    public Profile get(String id,int version) {
        return store.query(project,db->one(db,"SELECT * FROM lab_versions WHERE profile=? AND version=?",LabStore::read,id,version));
    }

    public Profile save(Profile profile){
        return store.write(project,db->save(db,profile,false));
    }
    /** Strict creation for imports. Any bad fixture or duplicate id rolls back the entire import. */
    public Profile create(Profile profile,List<Sample> samples){
        List<Sample> batch=List.copyOf(samples);
        return store.write(project,db->{
            Profile saved=save(db,profile,true);
            add(db,saved.id(),batch);
            return saved;
        });
    }
    private static Profile save(Connection db,Profile p,boolean create)throws SQLException{
        ProfileJson.validate(p);
        int prior=(int)number(db,"SELECT coalesce(max(version),0) FROM lab_versions WHERE profile=?",p.id());
        if(prior==0){
            require(p.version()==1,"LAB_REVISION");
            require(number(db,"SELECT count(*) FROM lab_profiles")<128,"LAB_PROFILE_LIMIT");
            execute(db,"INSERT INTO lab_profiles VALUES(?,0)",p.id());
        }else{
            active(db,p.id());
            require(!create && prior==p.version(),"LAB_STALE");
            require(prior<256,"LAB_VERSION_LIMIT");
        }
        Profile next=p.version(prior+1);
        String json=ProfileJson.write(next);
        require(ProfileJson.parse(json).equals(next),"LAB_FORMAT");
        execute(db,"INSERT INTO lab_versions VALUES(?,?,?,?)",p.id(),next.version(),System.currentTimeMillis(),json);
        require(number(db,"SELECT sum(octet_length(definition)) FROM lab_versions WHERE profile=?",p.id())<=8*MIB,
                "LAB_VERSION_LIMIT");
        require(number(db,"""
            SELECT sum(octet_length(definition)) FROM lab_versions v
            WHERE version=(SELECT max(version) FROM lab_versions WHERE profile=v.profile)""")<=8*MIB,"LAB_PROFILE_LIMIT");
        return next;
    }

    public void archive(String id,boolean archived){
        store.write(project,db->{
            require(execute(db,"UPDATE lab_profiles SET archived=? WHERE id=?",archived?1:0,id)==1,"LAB_MISSING");
            if(archived)execute(db,"DELETE FROM lab_bindings WHERE profile=?",id);
            return null;
        });
    }
    public void delete(String id){
        store.write(project,db->{
            require(execute(db,"DELETE FROM lab_profiles WHERE id=?",id)==1,"LAB_MISSING");
            return null;
        });
    }

    public Sample add(String profile,Sample sample){return addAll(profile,List.of(sample)).getFirst();}
    public List<Sample> addAll(String profile,List<Sample> samples){
        List<Sample> batch=List.copyOf(samples);
        return store.write(project,db->add(db,profile,batch));
    }
    private static List<Sample> add(Connection db,String profile,List<Sample> batch)throws SQLException{
        active(db,profile);
        require(batch.size()<=256 && number(db,"SELECT count(*) FROM lab_samples WHERE profile=?",profile)+batch.size()<=256,
                "LAB_SAMPLE_LIMIT");
        long volume=number(db,"SELECT coalesce(sum(size),0) FROM lab_samples WHERE profile=?",profile);
        var saved=new ArrayList<Sample>();
        for(Sample s:batch){
            require(s.id()==0 && s.length()<=MIB && (volume+=s.length())<=16*MIB,"LAB_SAMPLE_LIMIT");
            Project.checked(s.name(),256);
            Project.checked(s.sequence(),256);
            require(GROUPS.contains(s.group())&&Set.of("A","B","BOTH").contains(s.direction()),"LAB_SAMPLE");
            Project.checked(s.integrity(),64);
            String location=null,digest;
            byte[] fixture=s.fixture();
            if(s.anchor()!=null){
                InspectionService.ensure(db,s.anchor().range().source());
                location=JSON.toJson(s.anchor().range());
                digest=s.anchor().proof();
                require(s.length()>0 && digest.matches("tcp/1[.]0-[0-9a-f]{64}"),"LAB_PROOF");
            }else digest=proof(fixture);
            execute(db,"""
                INSERT INTO lab_samples(profile,name,cohort,series,direction,at,integrity,active,anchor,proof,fixture,size)
                VALUES(?,?,?,?,?,?,?,1,?,?,?,?)""",profile,s.name(),s.group(),s.sequence(),s.direction(),s.at(),s.integrity(),
                location,digest,fixture,s.length());
            saved.add(s.id(number(db,"SELECT last_insert_rowid()")));
        }
        return List.copyOf(saved);
    }
    public void remove(String profile,long sample){
        store.write(project,db->{
            active(db,profile);
            // Historical reports keep their exact corpus. An unused private fixture can be removed entirely.
            if(number(db,"SELECT EXISTS(SELECT 1 FROM lab_outcomes WHERE profile=? AND sample=?)",profile,sample)==1)
                require(execute(db,"UPDATE lab_samples SET active=0 WHERE profile=? AND id=? AND active=1",profile,sample)==1,"LAB_MISSING");
            else require(execute(db,"DELETE FROM lab_samples WHERE profile=? AND id=?",profile,sample)==1,"LAB_MISSING");
            return null;
        });
    }
    public List<Sample> samples(String profile){return samples(profile,1);}
    public List<Sample> archivedSamples(String profile){return samples(profile,0);}
    private List<Sample> samples(String profile,int active){
        return store.query(project,db->rows(db,"SELECT * FROM lab_samples WHERE profile=? AND active=? ORDER BY id",
                LabStore::readSample,profile,active));
    }
    static Sample readSample(ResultSet r)throws SQLException{
        String ref=r.getString("anchor"),digest=r.getString("proof");
        byte[] fixture=r.getBytes("fixture");
        InspectionBook.Anchor anchor=null;
        if(ref==null)require(proof(fixture).equals(digest),"LAB_PROOF");
        else{
            var range=JSON.fromJson(ref,InspectionService.Slice.class);
            require(range!=null&&JSON.toJson(range).equals(ref)&&range.length()==r.getInt("size")
                    && digest.matches("tcp/1[.]0-[0-9a-f]{64}"),"LAB_PROOF");
            anchor=new InspectionBook.Anchor(range,digest);
        }
        return new Sample(r.getLong("id"),r.getString("name"),r.getString("cohort"),r.getString("series"),
                r.getString("direction"),r.getLong("at"),r.getString("integrity"),anchor,fixture);
    }

    public List<Binding> bindings(){
        return store.query(project,db->rows(db,"SELECT scope,target,profile,version FROM lab_bindings ORDER BY scope,target",
                r->new Binding(r.getString(1),r.getString(2),r.getString(3),r.getInt(4))));
    }
    public void bind(Binding binding){
        require(SCOPES.contains(binding.scope()),"LAB_SCOPE");
        require(!Project.checked(binding.target(),512).isBlank(),"LAB_SCOPE");
        require(!binding.scope().equals("PROJECT")||binding.target().equals(project.id()),"LAB_SCOPE");
        store.write(project,db->{
            active(db,binding.profile());
            execute(db,"INSERT OR REPLACE INTO lab_bindings VALUES(?,?,?,?)",
                    binding.scope(),binding.target(),binding.profile(),binding.version());
            require(number(db,"SELECT count(*) FROM lab_bindings")<=1024,"LAB_BIND_LIMIT");
            return null;
        });
    }
    public void unbind(String scope,String target){
        store.write(project,db->execute(db,"DELETE FROM lab_bindings WHERE scope=? AND target=?",scope,target));
    }

    private static int bytes(String s,int limit){
        require(s!=null && s.length()<=limit,"LAB_REPORT_LIMIT");
        return s.getBytes(UTF_8).length;
    }
    private static void counts(Outcome o){
        require(o.complete()>=0&&o.partial()>=0&&o.invalid()>=0&&o.ambiguous()>=0&&o.remaining()>=0&&o.failed()>=0,"LAB_RESULT");
    }
    public Report record(Report r){return record(r,List.of());}
    public Report record(Report r,List<Outcome> baselines){
        List<Outcome> prior=List.copyOf(baselines);
        require(prior.isEmpty()||r.other()!=0&&prior.size()==r.outcomes().size(),"LAB_COMPARISON");
        require(r.id()==0 && DECISIONS.contains(r.decision()) && r.outcomes().size()<=256,"LAB_REPORT");
        int volume=bytes(r.hypothesis(),16384)+bytes(r.limits(),16384)+bytes(r.author(),256)
                +bytes(r.engine(),128)+bytes(r.diff(),MIB);
        for(Outcome o:r.outcomes()){
            counts(o);
            volume+=bytes(o.detail(),65536)+bytes(o.proof(),128)+bytes(o.status(),64);
        }
        for(int i=0;i<prior.size();i++){
            Outcome old=prior.get(i),current=r.outcomes().get(i);
            counts(old);
            require(old.sample()==current.sample()&&old.proof().equals(current.proof()),"LAB_COMPARISON");
            volume+=bytes(old.status(),64);
        }
        require(volume<=6*MIB,"LAB_REPORT_LIMIT");
        int total=volume;
        return store.write(project,db->{
            active(db,r.profile());
            execute(db,"""
                INSERT INTO lab_reports(profile,version,other,at,engine,decision,hypothesis,limits,author,diff,samples,volume)
                VALUES(?,?,?,?,?,?,?,?,?,?,?,?)""",r.profile(),r.version(),r.other()==0?null:r.other(),r.at(),r.engine(),
                r.decision(),r.hypothesis(),r.limits(),r.author(),r.diff(),r.outcomes().size(),total);
            long id=number(db,"SELECT last_insert_rowid()");
            int position=0;
            for(Outcome o:r.outcomes()){
                require(number(db,"""
                    SELECT count(*) FROM lab_samples WHERE profile=? AND id=? AND (?='' OR proof=?)""",
                    r.profile(),o.sample(),o.proof(),o.proof())==1,"LAB_PROOF");
                Outcome old=prior.isEmpty()?null:prior.get(position);
                execute(db,"INSERT INTO lab_outcomes VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)",r.profile(),id,position++,o.sample(),
                    o.status(),o.complete(),o.partial(),o.invalid(),o.ambiguous(),o.remaining(),o.failed(),o.proof(),o.detail(),
                    old==null?null:old.status(),old==null?null:old.complete(),old==null?null:old.partial(),old==null?null:old.invalid(),
                    old==null?null:old.ambiguous(),old==null?null:old.remaining(),old==null?null:old.failed());
            }
            return r.id(id);
        });
    }
    public String decision(String profile,int version){
        return store.query(project,db->one(db,"""
            SELECT coalesce((SELECT decision FROM lab_reports
                WHERE profile=? AND version=? ORDER BY id DESC LIMIT 1),'UNKNOWN')""",r->r.getString(1),profile,version));
    }
    public List<Report> history(String profile){return history(profile,Long.MAX_VALUE);}
    /** At most 100 results and 8 MiB of text. Pass the last id as the exclusive cursor. */
    public List<Report> history(String profile,long before){
        return store.query(project,db->transaction(db,c->{
            var results=new ArrayList<Report>();
            int volume=0;
            try(var q=prepare(c,"SELECT * FROM lab_reports WHERE profile=? AND id<? ORDER BY id DESC LIMIT 100",profile,before);
                var r=q.executeQuery()){
                while(r.next()){
                    if((volume+=r.getInt("volume"))>8*MIB)break;
                    long id=r.getLong("id");
                    List<Outcome> outcomes=rows(c,"SELECT * FROM lab_outcomes WHERE report=? ORDER BY position",
                            o->new Outcome(o.getLong("sample"),o.getString("status"),o.getInt("complete"),o.getInt("partial"),
                                    o.getInt("invalid"),o.getInt("ambiguous"),o.getLong("remaining"),o.getInt("failed"),
                                    o.getString("proof"),o.getString("detail")),id);
                    require(outcomes.size()==r.getInt("samples"),"LAB_RESULT");
                    results.add(new Report(id,profile,r.getInt("version"),r.getInt("other"),r.getLong("at"),
                            r.getString("engine"),r.getString("decision"),r.getString("hypothesis"),r.getString("limits"),
                            r.getString("author"),outcomes,r.getString("diff")));
                }
            }
            return List.copyOf(results);
        }));
    }
}
