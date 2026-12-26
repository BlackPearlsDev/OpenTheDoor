package openthedoor.scan.formats;

import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

import openthedoor.scan.*;
import openthedoor.scan.Analysis.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.*;

final class CoverageTest {
    @TempDir Path temp;

    @Test void structuralOutcomesAreDisjointEvenWhenStringsWereRead() throws Exception {
        var file=temp.resolve("sample.zip");
        try(var z=new ZipOutputStream(Files.newOutputStream(file))){
            z.putNextEntry(new ZipEntry("opaque.bin")); z.write(new byte[8]);
            z.putNextEntry(new ZipEntry("broken.dat")); z.write(new byte[]{'M','Z'});
            z.putNextEntry(new ZipEntry("future.dat"));
            z.write(new byte[]{(byte)0xaf,27,(byte)0xb1,(byte)0xfa,99,0,0,0});
        }
        var engine=new UniversalAnalyzer();
        var c=Coverage.of(engine.analyze(file,Options.DEFAULT,x->{}));
        assertEquals(4,c.inventoried());
        assertEquals(1,c.analyzed());
        assertEquals(2,c.unsupported());
        assertEquals(1,c.recognized());
        assertEquals(1,c.invalid());
        assertTrue(c.missing().contains("IL2CPP"));
        var quick=Coverage.of(engine.analyze(file,new Options(ScanLimits.DEFAULT,0,4,false,false,false,""),x->{}));
        assertEquals(quick.inventoried(),quick.ignored());
        assertEquals(0,quick.analyzed());
        assertEquals(Set.of("STRING","ENGINE","PROTOCOL","METADATA"),Set.copyOf(quick.disabled()));
    }

    @Test void aFullPreviewBudgetLeavesRoomForTypedLiteralsAndIndependentMetadata() throws Exception {
        var file=temp.resolve("sample.zip");
        try(var z=new ZipOutputStream(Files.newOutputStream(file))){
            z.putNextEntry(new ZipEntry("first.txt")); z.write("ordinary preview text\nmore text\n".getBytes());
            z.putNextEntry(new ZipEntry("global-metadata.dat")); z.write(FixturesTestData.il2cpp(29));
        }
        for(int max:new int[]{1,0}){
            var data=new UniversalAnalyzer().analyze(file,new Options(ScanLimits.DEFAULT,max,4,true,true,true,""),x->{});
            assertTrue(data.facts().stream().allMatch(f->!f.analyzer().isBlank()&&!f.analyzerVersion().isBlank()));
            var strings=data.facts().stream().filter(f->f.kind().equals("STRING")).toList();
            assertEquals(max,strings.size());
            if(max>0){
                assertEquals("IL2CPP_LITERAL",strings.getFirst().key());
                assertEquals("openthedoor.formats",strings.getFirst().analyzer());
                assertTrue(data.limited());
            }
            assertTrue(data.facts().stream().anyMatch(f->f.key().equals("il2cpp.types")));
        }
    }
}
