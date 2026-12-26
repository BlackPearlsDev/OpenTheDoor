package openthedoor.storage;

import java.sql.*;

/** Schema 7. A packet never doubles as a listener event. All capture keys are project-local. */
final class DiscoverySchema {
    private DiscoverySchema(){}
    static void migrate(Statement s)throws SQLException{
        s.execute("""
                CREATE TABLE captures(
                    id INTEGER PRIMARY KEY,source TEXT NOT NULL, state TEXT NOT NULL, started INTEGER NOT NULL,
                    elapsed INTEGER DEFAULT 0, name TEXT DEFAULT '',path TEXT DEFAULT '',format TEXT DEFAULT '',
                    digest TEXT DEFAULT '',filter TEXT DEFAULT '',keep_bytes INTEGER NOT NULL, total INTEGER DEFAULT 0,
                    position INTEGER DEFAULT 0,delivered INTEGER DEFAULT 0,accepted INTEGER DEFAULT 0,
                    stored INTEGER DEFAULT 0,bytes INTEGER DEFAULT 0,truncated INTEGER DEFAULT 0,rejected INTEGER DEFAULT 0,
                    incomplete INTEGER DEFAULT 0,observed INTEGER,dropped INTEGER,pressure INTEGER DEFAULT 0,
                    first INTEGER,last INTEGER,flows INTEGER DEFAULT 0,destinations INTEGER DEFAULT 0,domains INTEGER DEFAULT 0,
                    warnings INTEGER DEFAULT 0,issue TEXT DEFAULT '',part_size INTEGER NOT NULL
                ) STRICT""");
        s.execute("CREATE INDEX capture_domain ON endpoints(lower(rtrim(domain,'.')))");
        s.execute("CREATE INDEX capture_time ON captures(started DESC)");
        s.execute("""
                CREATE TABLE capture_interfaces(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,section INTEGER,iface INTEGER,
                    link INTEGER,snaplen INTEGER,resolution INTEGER,offset INTEGER,name TEXT,description TEXT,
                    ticks INTEGER,observed INTEGER,dropped INTEGER,
                    PRIMARY KEY(capture,section,iface)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_packets(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE, seq INTEGER,section INTEGER,iface INTEGER,
                    ticks INTEGER,at INTEGER,original INTEGER,size INTEGER,position INTEGER,part INTEGER,flow INTEGER,
                    network TEXT,transport TEXT,src TEXT,sport INTEGER,dst TEXT,dport INTEGER,flags INTEGER,
                    app TEXT,status TEXT,issue TEXT,vlan TEXT,host TEXT,body BLOB,PRIMARY KEY(capture,seq),
                    FOREIGN KEY(capture,section,iface) REFERENCES capture_interfaces(capture,section,iface)
                ) WITHOUT ROWID,STRICT""");
        s.execute("CREATE INDEX packet_flow ON capture_packets(capture,flow,seq)");
        s.execute("""
                CREATE TABLE capture_flows(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,id INTEGER,section INTEGER,iface INTEGER,
                    src TEXT,sport INTEGER,dst TEXT,dport INTEGER,transport TEXT,app TEXT,
                    domain TEXT,first INTEGER,last INTEGER,packets INTEGER,sent INTEGER,received INTEGER,
                    state TEXT,host_seq INTEGER,dns_seq INTEGER,PRIMARY KEY(capture,id)
                ) WITHOUT ROWID,STRICT""");
        s.execute("CREATE INDEX flow_destination ON capture_flows(capture,dst,dport,transport)");
        s.execute("""
                CREATE TABLE capture_dns(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,seq INTEGER,n INTEGER,domain TEXT,
                    type TEXT,value TEXT,ttl INTEGER,response INTEGER,rcode INTEGER,request INTEGER,dnsid INTEGER,
                    PRIMARY KEY(capture,seq,n), FOREIGN KEY(capture,seq) REFERENCES capture_packets(capture,seq)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_tls(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,seq INTEGER,kind TEXT,offered TEXT,negotiated TEXT,
                    sni TEXT,alpn TEXT,ech INTEGER,hint TEXT,PRIMARY KEY(capture,seq),
                    FOREIGN KEY(capture,seq) REFERENCES capture_packets(capture,seq)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_processes(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,seq INTEGER,at INTEGER,pid INTEGER,
                    name TEXT,source TEXT,confidence TEXT,PRIMARY KEY(capture,seq),
                    FOREIGN KEY(capture,seq) REFERENCES capture_packets(capture,seq)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_names(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,section INTEGER,address TEXT,name TEXT,
                    PRIMARY KEY(capture,section,address,name)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_issues(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,code TEXT,seq INTEGER,count INTEGER,
                    PRIMARY KEY(capture,code)
                ) WITHOUT ROWID,STRICT""");
        s.execute("""
                CREATE TABLE capture_matches(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,endpoint INTEGER REFERENCES endpoints(id) ON DELETE CASCADE,
                    flow INTEGER,seq INTEGER,reason TEXT,confidence TEXT,
                    PRIMARY KEY(capture,endpoint,flow,reason)
                ) WITHOUT ROWID,STRICT""");
        s.execute("CREATE INDEX matches_by_flow ON capture_matches(capture,flow)");
        s.execute("""
                CREATE TABLE capture_reviews(
                    capture INTEGER REFERENCES captures ON DELETE CASCADE,endpoint INTEGER REFERENCES endpoints(id) ON DELETE CASCADE,
                    flow INTEGER,inquiry INTEGER REFERENCES inquiries(id) ON DELETE CASCADE,
                    PRIMARY KEY(capture,endpoint,flow)
                ) WITHOUT ROWID,STRICT""");
    }
    static void recover(Connection db)throws SQLException{
        try(var s=db.createStatement()){
            s.executeUpdate("UPDATE captures SET state='INTERRUPTED',issue='INTERRUPTED' WHERE state='ACTIVE'");
        }
    }
    static boolean intact(Connection db)throws SQLException{
        return Database.number(db,"""
                SELECT NOT EXISTS(
                  SELECT 1 FROM captures c LEFT JOIN (
                    SELECT capture,count(*) n,sum(size) bytes,sum(size<original) short,sum(body IS NOT NULL) bodies,
                      sum(original<size OR size<0 OR length(body)<>size OR seq<1) broken
                    FROM capture_packets GROUP BY capture
                  ) x ON x.capture=c.id
                  WHERE c.stored<>coalesce(x.n,0) OR c.bytes<>coalesce(x.bytes,0)
                    OR c.truncated<>coalesce(x.short,0) OR c.stored*c.keep_bytes<>coalesce(x.bodies,0)
                    OR x.broken>0 OR c.delivered<>c.accepted+c.rejected
                    OR c.accepted<c.stored+c.incomplete OR (c.state NOT IN ('ACTIVE','INTERRUPTED') AND c.accepted<>c.stored+c.incomplete)
                )""")==1;
    }
}
