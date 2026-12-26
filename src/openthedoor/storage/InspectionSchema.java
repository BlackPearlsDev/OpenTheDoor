package openthedoor.storage;

import java.sql.*;

/** Schema 8 stores evidence links, references and summaries, never a second set of packets. */
final class InspectionSchema {
    private InspectionSchema(){}
    static void migrate(Statement s)throws SQLException{
        s.execute("""
            CREATE TABLE inspected_streams(
                capture INTEGER,source TEXT,flow INTEGER,reverse INTEGER,revision TEXT,updated INTEGER,
                state TEXT,observed INTEGER,unique_bytes INTEGER,duplicate INTEGER,retransmissions INTEGER,
                gaps INTEGER,missing INTEGER,overlaps INTEGER,conflicts INTEGER,extent INTEGER,
                start_known INTEGER,end_known INTEGER,reset INTEGER,fragmented INTEGER,segments INTEGER,
                ranges TEXT,partial_index INTEGER,first_seq INTEGER,last_seq INTEGER,
                PRIMARY KEY(capture,source,flow,reverse)
            ) WITHOUT ROWID,STRICT""");
        s.execute("""
            CREATE TABLE packet_findings(
                capture INTEGER,source TEXT,seq INTEGER,flow INTEGER,reverse INTEGER,stream INTEGER,
                offset INTEGER,length INTEGER,format TEXT,status TEXT,revision TEXT,updated INTEGER,
                PRIMARY KEY(capture,source,seq,flow,reverse,stream,offset,length,format)
            ) WITHOUT ROWID,STRICT""");
        s.execute("""
            CREATE TABLE inspection_groups(
                id INTEGER PRIMARY KEY,name TEXT NOT NULL,hypothesis TEXT NOT NULL,updated INTEGER
            ) STRICT""");
        s.execute("""
            CREATE TABLE inspection_members(
                group_id INTEGER REFERENCES inspection_groups ON DELETE CASCADE,
                anchor TEXT,proof TEXT,created INTEGER,PRIMARY KEY(group_id,anchor)
            ) WITHOUT ROWID,STRICT""");
        s.execute("""
            CREATE TABLE packet_annotations(
                id INTEGER PRIMARY KEY,author TEXT,created INTEGER,kind TEXT,anchor TEXT,proof TEXT,
                inquiry INTEGER REFERENCES inquiries ON DELETE CASCADE
            ) STRICT""");
        s.execute("""
            CREATE TABLE binary_comparisons(
                id INTEGER PRIMARY KEY,created INTEGER,a TEXT,b TEXT,proof_a TEXT,proof_b TEXT,
                mode TEXT,identical INTEGER,modified INTEGER,inserted INTEGER,deleted INTEGER
            ) STRICT""");
        s.execute("""
            CREATE TABLE inspection_profiles(
                name TEXT PRIMARY KEY,framing TEXT,size INTEGER,delimiter TEXT,updated INTEGER
            ) STRICT""");
    }
}
