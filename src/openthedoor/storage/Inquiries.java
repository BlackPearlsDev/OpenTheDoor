package openthedoor.storage;

import java.sql.*;
import java.util.*;
import static openthedoor.storage.Database.*;

/** Human judgements and links are separate from scanner observations. */
public final class Inquiries {
    public static final List<String> STATES=List.of("UNKNOWN","POSSIBLE","LIKELY","CONFIRMED","REFUTED");
    public record Inquiry(long id,String title,String note,String status,boolean pinned,long modified) {}
    public record Link(long run,int position,String kind,String value,String path,long offset,String session) {}
    public record Revision(long at,String kind,long ref,String subject,String previous,String current,String detail) {}

    private final ProjectStore store;
    private final Project project;
    public Inquiries(ProjectStore store,Project project) {
        this.store=store;
        this.project=project;
    }
    public List<Inquiry> list() {
        return store.query(project,db->rows(db,"SELECT * FROM inquiries ORDER BY pinned DESC,modified DESC,id DESC",
                r->new Inquiry(r.getLong(1),r.getString(2),r.getString(3),r.getString(4),r.getBoolean(5),r.getLong(6))));
    }
    public List<Revision> history(int offset) {
        return store.query(project,db->rows(db,"""
                SELECT at,kind,ref,subject,previous,current,detail FROM research_history WHERE kind<>'GUIDE'
                ORDER BY at DESC,id DESC LIMIT 100 OFFSET ?""",
                r->new Revision(r.getLong(1),r.getString(2),r.getLong(3),r.getString(4),r.getString(5),
                        r.getString(6),r.getString(7)),offset));
    }
    private static void log(Connection db,String kind,long id,String subject,String prior,String current,String detail)
            throws SQLException {
        execute(db,"INSERT INTO research_history(at,kind,ref,subject,previous,current,detail) VALUES(?,?,?,?,?,?,?)",
                System.currentTimeMillis(),kind,id,subject,prior,current,detail);
    }
    public long save(long id,String title,String note,String status,boolean pinned) {
        String name=Project.title(title);
        Project.checked(note,10000);
        if (!STATES.contains(status)) throw new IllegalArgumentException("Invalid status");
        return store.write(project,db->{
            long key=id;
            String before="";
            if (id==0) {
                execute(db,"INSERT INTO inquiries(title,note,status,pinned,modified) VALUES(?,?,?,?,?)",
                        name,note,status,pinned?1:0,System.currentTimeMillis());
                key=number(db,"SELECT last_insert_rowid()");
            } else {
                before=one(db,"SELECT status FROM inquiries WHERE id=?",r->r.getString(1),id);
                execute(db,"UPDATE inquiries SET title=?,note=?,status=?,pinned=?,modified=? WHERE id=?",
                        name,note,status,pinned?1:0,System.currentTimeMillis(),id);
            }
            log(db,"INQUIRY",key,name,before,status,(pinned?"★ ":"")+note);
            return key;
        });
    }
    /** Pin one exact observation without copying its potentially sensitive text into a title. */
    public long pin(long run,int position,String title) {
        String name=Project.title(title);
        return store.write(project,db->{
            long cache=number(db,"SELECT cache FROM research_runs WHERE run=?",run);
            execute(db,"INSERT INTO inquiries(title,note,status,pinned,modified) VALUES(?,'','UNKNOWN',1,?)",
                    name,System.currentTimeMillis());
            long id=number(db,"SELECT last_insert_rowid()");
            execute(db,"INSERT INTO inquiry_evidence VALUES(?,?,?,?)",id,run,cache,position);
            log(db,"INQUIRY",id,name,"","UNKNOWN","★");
            log(db,"LINK",id,"#"+run+" · "+position,"","","");
            return id;
        });
    }

    public List<Link> links(long id) {
        return store.query(project,db->rows(db,"""
                SELECT e.run,e.position,o.kind,o.value,o.path,o.byte_offset,'' FROM inquiry_evidence e
                JOIN observations o ON e.cache=o.cache AND e.position=o.position WHERE e.inquiry=?
                UNION ALL SELECT 0,-1,'SESSION',s.name,'',-1,s.id FROM inquiry_sessions i
                JOIN sessions s ON s.id=i.session WHERE i.inquiry=? ORDER BY 1 DESC,2""",
                r->new Link(r.getLong(1),r.getInt(2),r.getString(3),r.getString(4),r.getString(5),r.getLong(6),r.getString(7)),id,id));
    }
    public void attach(long id,long run,List<Integer> positions) {
        store.write(project,db->{
            long cache=number(db,"SELECT cache FROM research_runs WHERE run=?",run);
            for (int position:positions) {
                if (execute(db,"INSERT INTO inquiry_evidence VALUES(?,?,?,?) ON CONFLICT DO NOTHING",id,run,cache,position)>0)
                    log(db,"LINK",id,"#"+run+" · "+position,"","","");
            }
            return null;
        });
    }
    public void session(long id,String session) {
        store.write(project,db->{
            if (execute(db,"INSERT INTO inquiry_sessions VALUES(?,?) ON CONFLICT DO NOTHING",id,session)>0)
                log(db,"SESSION",id,session,"","","");
            return null;
        });
    }
    public void detach(long id,Link link) {
        store.write(project,db->{
            int count=link.session().isEmpty()
                    ? execute(db,"DELETE FROM inquiry_evidence WHERE inquiry=? AND run=? AND position=?",id,link.run(),link.position())
                    : execute(db,"DELETE FROM inquiry_sessions WHERE inquiry=? AND session=?",id,link.session());
            if (count>0) log(db,"UNLINK",id,link.session().isEmpty() ? "#"+link.run()+" · "+link.position() : link.session(),"","","");
            return null;
        });
    }
}
