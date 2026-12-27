package openthedoor.lab;

import java.util.List;
import java.util.Map;

/** Immutable interchange between designer, codecs, storage and offline validation. */
public final class Protocol {
    private Protocol() {}
    public static final String FORMAT="otd.protocol/1";
    public record Profile(String format,String id,String name,String description,String author,int version,String transport,Framing framing,List<Message> messages,List<Step> pipeline) {
        public Profile {messages=List.copyOf(messages);pipeline=List.copyOf(pipeline);}
        public Profile version(int n) {return new Profile(format,id,name,description,author,n,transport,framing,messages,pipeline);}
        public Profile identity(String key,String title) {return new Profile(format,key,title,description,author,1,transport,framing,messages,pipeline);}
    }
    public record Framing(String kind,int size,int offset,int width,String order,int header,boolean inclusive,int min,int max,String delimiter) {
        public static Framing single(){return new Framing("SINGLE",0,0,2,"BE",0,false,1,1048576,"");}
    }
    public record Message(String name,String id,String direction,List<Field> fields) {
        public Message {fields=List.copyOf(fields);}
    }
    public record Field(String name,String type,int offset,int size,String order,String lengthFrom,String countFrom,int count,String condition,String constant,String min,String max,String delimiter,int prefix,Map<String,String> labels,String description,List<Field> children) {
        public Field {labels=java.util.Collections.unmodifiableMap(new java.util.TreeMap<>(Map.copyOf(labels)));children=List.copyOf(children);}
        public static Field of(String name,String type){return new Field(name,type,-1,-1,"BE","","",1,"","","","","",0,Map.of(),"",List.of());}
    }
    public record Step(String kind,int offset,int size,String parameter) {}
    public record Decoded(String status,String message,List<Value> fields,int consumed,int remaining,List<String> issues,List<String> candidates) {
        public Decoded {fields=List.copyOf(fields);issues=List.copyOf(issues);candidates=List.copyOf(candidates);}
    }
    public record Value(String path,String type,int offset,int length,String value,String issue) {}
    public record Split(List<Part> parts,int remaining,String status) {
        public Split {parts=List.copyOf(parts);}
    }
    public record Part(int offset,int length,int bodyOffset,int bodyLength,String status) {}
    public record Guess(Framing framing,int compatible,int incompatible,long unexplained,int complete,int partial,List<Integer> counterexamples,String limit) {
        public Guess {counterexamples=List.copyOf(counterexamples);}
    }
    public record Stage(Step step,byte[] input,byte[] output,String status,String note,String version) {
        public Stage {input=input.clone();output=output.clone();}
        @Override public byte[] input(){return input.clone();}
        @Override public byte[] output(){return output.clone();}
    }
    public record Derived(byte[] bytes,List<Stage> stages,String status) {
        public Derived {stages=List.copyOf(stages);bytes=bytes.clone();}
        @Override public byte[] bytes(){return bytes.clone();}
    }
    public record Sample(long id,String name,String group,String sequence,String direction,long at,String integrity,openthedoor.storage.InspectionBook.Anchor anchor,byte[] fixture) {
        public int length(){return anchor==null?fixture.length:anchor.range().length();}
        public Sample id(long n){return new Sample(n,name,group,sequence,direction,at,integrity,anchor,fixture);}
        public Sample {if((anchor==null)==(fixture==null))throw new IllegalArgumentException("ORIGIN");fixture=fixture==null?null:fixture.clone();}
        @Override public byte[] fixture(){return fixture==null?null:fixture.clone();}
    }
    public record Outcome(long sample,String status,int complete,int partial,int invalid,int ambiguous,long remaining,int failed,String proof,String detail) {}
    public record Report(long id,String profile,int version,int other,long at,String engine,String decision,String hypothesis,String limits,String author,List<Outcome> outcomes,String diff) {
        public Report {outcomes=List.copyOf(outcomes);}
        public Report id(long n){return new Report(n,profile,version,other,at,engine,decision,hypothesis,limits,author,outcomes,diff);}
    }
    public record Binding(String scope,String target,String profile,int version) {}
    public record Readout(String status,int offset,int length,int bodyOffset,int bodyLength,Derived derived,Decoded decoded){}
    public record Trial(String status,List<Readout> messages,int remaining,String integrity){
        public Trial {messages=List.copyOf(messages);}
    }
}
