package openthedoor.storage;

import java.util.*;
import java.util.function.BooleanSupplier;
import java.io.IOException;
import static openthedoor.storage.InspectionService.*;
import static openthedoor.storage.Database.*;
import openthedoor.inspection.binary.BinaryTools;

/** Private, project-scoped evidence. A link remains legible after deletion but cannot silently migrate. */
public final class InspectionBook {
    public static final List<String> KINDS=List.of("RANGE","PACKET","MESSAGE","FLOW","FIELD","DIFFERENCE","FRAMING","STRUCTURE");
    public record Anchor(Slice range,String proof){}
    public record Note(long id,String author,long created,String kind,Anchor anchor,long inquiry,String note,String state){}
    public record Group(long id,String name,String hypothesis,long count){}
    public record Profile(String framing,int size,String delimiter){}
    public record Compared(long id,Anchor a,Anchor b,BinaryTools.Diff diff,byte[] left,byte[] right){}
    public record Saved(long id,Anchor a,Anchor b,String mode,int identical,int modified,int inserted,int deleted){}
    private final InspectionService service;
    private final ProjectStore store;
    private final Project project;
    public InspectionBook(InspectionService service){
        this.service=service;
        store=service.store;project=service.project;
    }
    private static Anchor parse(String text,String proof){return new Anchor(JSON.fromJson(text,Slice.class),proof);}
    public Anchor anchor(Slice range,BooleanSupplier cancel)throws Exception{
        if(range.length()==0)throw new IOException("EMPTY");
        return new Anchor(range,proof(service.bytes(range,cancel)));
    }
    public byte[] verify(Anchor ref,BooleanSupplier cancel)throws Exception{
        byte[] bytes=service.bytes(ref.range,cancel);
        if(!proof(bytes).equals(ref.proof))throw new IOException("STALE");
        return bytes;
    }
    public long annotate(Slice range,String kind,String author,String note,String state)throws Exception{
        if(!KINDS.contains(kind)||!Inquiries.STATES.contains(state)||Project.checked(note,10000).isBlank())
            throw new IllegalArgumentException("ANNOTATION");
        String local=Project.title(author);
        var ref=anchor(range,()->false);
        long now=System.currentTimeMillis();
        String title=kind+"  #"+(range.stream()?range.flow():range.seq())+"  @"+range.offset()+" +"+range.length();
        return store.write(project,db->{
            ensure(db,range.source());
            execute(db,"INSERT INTO inquiries(title,note,status,pinned,modified) VALUES(?,?,?,1,?)",title,note,state,now);
            long id=number(db,"SELECT last_insert_rowid()");
            execute(db,"INSERT INTO research_history(at,kind,ref,subject,previous,current,detail) VALUES(?,?,?,?,?,?,?)",
                    now,"INQUIRY",id,title,"",state,note);
            execute(db,"INSERT INTO packet_annotations(author,created,kind,anchor,proof,inquiry) VALUES(?,?,?,?,?,?)",
                    local,now,kind,JSON.toJson(range),ref.proof,id);
            return number(db,"SELECT last_insert_rowid()");
        });
    }
    public List<Note> notes(){
        return store.query(project,db->rows(db,"""
            SELECT a.id,a.author,a.created,a.kind,a.anchor,a.proof,a.inquiry,i.note,i.status
            FROM packet_annotations a JOIN inquiries i ON a.inquiry=i.id ORDER BY a.id DESC LIMIT 1000""",
            r->new Note(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4),parse(r.getString(5),r.getString(6)),
                r.getLong(7),r.getString(8),r.getString(9))));
    }
    public List<Group> groups(){
        return store.query(project,db->rows(db,"""
            SELECT g.id,g.name,g.hypothesis,count(m.anchor) FROM inspection_groups g
            LEFT JOIN inspection_members m ON m.group_id=g.id GROUP BY g.id ORDER BY g.updated DESC,g.id DESC LIMIT 1000""",
            r->new Group(r.getLong(1),r.getString(2),r.getString(3),r.getLong(4))));
    }
    public long group(long id,String title,String hypothesis){
        String name=Project.title(title);
        Project.checked(hypothesis,10000);
        return store.write(project,db->{
            if(id==0){
                execute(db,"INSERT INTO inspection_groups(name,hypothesis,updated) VALUES(?,?,?)",
                    name,hypothesis,System.currentTimeMillis());
                return number(db,"SELECT last_insert_rowid()");
            }
            if(execute(db,"UPDATE inspection_groups SET name=?,hypothesis=?,updated=? WHERE id=?",
                name,hypothesis,System.currentTimeMillis(),id)!=1)throw new IllegalArgumentException("MISSING");
            return id;
        });
    }
    public List<Anchor> members(long id){
        return store.query(project,db->rows(db,"SELECT anchor,proof FROM inspection_members WHERE group_id=? ORDER BY created,anchor",
                r->parse(r.getString(1),r.getString(2)),id));
    }
    public void add(long group,List<Slice> ranges,BooleanSupplier cancel)throws Exception{
        if(ranges.isEmpty()||ranges.size()>256)throw new IllegalArgumentException("COUNT");
        var refs=new ArrayList<Anchor>();
        for(var range:ranges)refs.add(anchor(range,cancel));
        store.write(project,db->{
            for(var ref:refs){
                check(cancel);
                ensure(db,ref.range.source());
                execute(db,"INSERT OR IGNORE INTO inspection_members VALUES(?,?,?,?)",group,JSON.toJson(ref.range),
                        ref.proof,System.currentTimeMillis());
            }
            if(number(db,"SELECT count(*) FROM inspection_members WHERE group_id=?",group)>256)
                throw new IllegalArgumentException("COUNT");
            return null;
        });
    }
    public void remove(long group,Anchor ref){
        store.write(project,db->execute(db,"DELETE FROM inspection_members WHERE group_id=? AND anchor=? AND proof=?",
                group,JSON.toJson(ref.range),ref.proof));
    }
    public BinaryTools.Analysis analyze(long group,BooleanSupplier cancel)throws Exception{
        var samples=new ArrayList<byte[]>();
        int total=0;
        for(var ref:members(group)){
            if((total+=ref.range.length())>16*BinaryTools.MAX_BYTES)throw new IllegalArgumentException("LIMIT");
            samples.add(verify(ref,cancel));
        }
        return BinaryTools.analyze(samples);
    }
    public Compared compare(Anchor a,Anchor b,boolean align,BooleanSupplier cancel)throws Exception{
        byte[] left=verify(a,cancel),right=verify(b,cancel);
        var diff=BinaryTools.compare(left,right,align);
        check(cancel);
        long id=store.write(project,db->{
            ensure(db,a.range.source());ensure(db,b.range.source());
            execute(db,"""
                INSERT INTO binary_comparisons(created,a,b,proof_a,proof_b,mode,identical,modified,inserted,deleted)
                VALUES(?,?,?,?,?,?,?,?,?,?)""",System.currentTimeMillis(),JSON.toJson(a.range),JSON.toJson(b.range),
                a.proof,b.proof,diff.mode(),diff.identical(),diff.modified(),diff.inserted(),diff.deleted());
            return number(db,"SELECT last_insert_rowid()");
        });
        return new Compared(id,a,b,diff,left,right);
    }
    public List<Saved> saved(){
        return store.query(project,db->rows(db,"""
            SELECT id,a,proof_a,b,proof_b,mode,identical,modified,inserted,deleted
            FROM binary_comparisons ORDER BY id DESC LIMIT 1000""",
            r->new Saved(r.getLong(1),parse(r.getString(2),r.getString(3)),parse(r.getString(4),r.getString(5)),
                r.getString(6),r.getInt(7),r.getInt(8),r.getInt(9),r.getInt(10))));
    }
    public void profile(String name,String framing,int size,String delimiter){
        Project.title(name);Project.checked(delimiter,192);
        BinaryTools.frame(new byte[0],framing,size,delimiter);
        store.write(project,db->execute(db,"INSERT OR REPLACE INTO inspection_profiles VALUES(?,?,?,?,?)",
                name,framing,size,delimiter,System.currentTimeMillis()));
    }
    public Optional<Profile> profile(String name){
        return store.query(project,db->rows(db,"SELECT framing,size,delimiter FROM inspection_profiles WHERE name=?",
                r->new Profile(r.getString(1),r.getInt(2),r.getString(3)),name).stream().findFirst());
    }
}
