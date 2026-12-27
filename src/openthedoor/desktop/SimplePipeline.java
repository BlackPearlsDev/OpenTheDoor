package openthedoor.desktop;

import java.util.*;
import javafx.scene.layout.VBox;
import openthedoor.storage.AutoMessages.*;
import openthedoor.storage.CaptureDiagnostics.Report;
import static openthedoor.desktop.GuideUi.*;

/** The totals describe the capture. The interpretation describes the page visible at click time. */
final class SimplePipeline {
    private final SimpleWorkspace workspace;
    private final GuidedPane guide;
    SimplePipeline(SimpleWorkspace workspace,GuidedPane guide){this.workspace=workspace;this.guide=guide;}
    private String t(String key,Object... values){return workspace.t("pipe."+key).formatted(values);}

    VBox view(Page page,List<Row> visible){
        var box=new VBox(7,caption(t("reading")));
        box.setId("simple-pipeline");
        var source=guide.monitor.capture;
        var job=guide.monitor.captureJob();
        var data=guide.ui.discovery.service().data();
        guide.ui.async(()->data.diagnostics(source,job),r->{
            if(!source.equals(guide.monitor.capture))return;
            box.getChildren().clear();
            render(box,r,page,visible);
            box.setId("simple-pipeline-ready");
        },()->box.getChildren().setAll(warning(t("failed"))));
        return box;
    }

    private void render(VBox box,Report r,Page page,List<Row> visible){
        var nodes=box.getChildren();
        nodes.add(section(t("source")));
        nodes.add(text(t("frames",r.count("delivered"),r.count("accepted"),r.count("rejected"),r.count("stored"))));
        nodes.add(caption(t("totalFlows",r.count("flows"))));
        boolean android=r.count("android")==1;
        if(android){
            if(r.count("FOREIGN")>0)nodes.add(warning(t("foreign",r.count("FOREIGN"),r.count("OTHER_SYSTEM_RANGE"),r.count("OTHER_APP_RANGE"))));
            else if(r.count("excluded")>0)nodes.add(warning(t("legacyForeign")));
            if(r.count("UID_MINUS_ONE")>0)nodes.add(warning(t("missing",r.count("UID_MINUS_ONE"),r.count("SOCKET"))));
            if(r.count("VALID")==0 && r.count("delivered")>0)nodes.add(warning(t("absent")));
            nodes.add(text(t("identified",r.count("owners"),r.count("stored"),r.count("MATCH"),r.count("SOCKET"))));
            nodes.add(caption(t("scope")));
            if(r.count("RESOLVER")>0)nodes.add(caption(t("checked")));
            if(r.historic())nodes.add(caption(t("historic")));
            else {
                nodes.add(caption(t("extensions",r.count("VALID"),r.count("MISSING"),r.count("SHORT"),r.count("INVALID"))));
                nodes.add(caption(t("noUid",r.count("MISSING")+r.count("SHORT")+r.count("INVALID"))));
                nodes.add(caption(t("names",r.count("LABEL_EMPTY"),r.count("LABEL_INVALID"),r.count("LABEL_LIMIT"),r.count("PACKAGE_ONLY"))));
                nodes.add(caption(t("uids",r.count("UID_UNKNOWN"),r.count("SHARED"),r.count("ADB"),r.count("CHECKS"),r.count("CHECK_ERRORS"))));
                if(!r.active() && r.count("QUEUED_OWNER")>r.count("owners"))
                    nodes.add(warning(t("loss",r.count("QUEUED_OWNER")-r.count("owners"))));
            }
        }
        if(r.count("snaplen")>0)nodes.add(caption(t("header",r.count("link"),r.count("snaplen"))));
        nodes.add(caption(t("integrity",r.count("truncated"),r.count("incomplete"),r.count("pressure"),
                r.counts().containsKey("dropped")?Long.toString(r.count("dropped")):workspace.t("unknown"))));
        if(r.count("CUT")+r.count("READER_INVALID")>0)nodes.add(warning(t("reader",r.count("CUT"),r.count("READER_INVALID"))));
        if(page==null){nodes.add(caption(t("noPage")));return;}

        var s=page.stats();
        nodes.add(section(t("page")));
        nodes.add(text(t("flows",s.events(),s.contextEvents(),s.tcpFlows(),s.withoutPayload(),s.retransmissions(),s.groupedMetadata())));
        if(s.gaps()>0 || s.conflicts()>0 || s.limitedFlows()>0)
            nodes.add(warning(t("gaps",s.gaps(),s.conflicts(),s.limitedFlows())));
        if(s.clippedRows()>0 || s.deferredRows()>0)nodes.add(warning(t("clipped",s.clippedRows(),s.deferredRows())));
        int read=0,partial=0,fragment=0,unknown=0,encrypted=0,missing=0,resets=0;
        for(var row:page.rows()){
            if(row.category().equals("ENCRYPTED"))encrypted++;
            else if(row.note().equals("TCP_RESET"))resets++;
            else if(row.note().equals("NO_BYTES"))missing++;
            else if(Set.of("GAP","TRUNCATED","FRAGMENT","CONFLICT").contains(row.note()))fragment++;
            else if(Set.of("CANDIDATE","FRAMED","FRAMED_PREVIEW","PROTO_WIRE","UNSUPPORTED").contains(row.note()))partial++;
            else if(row.category().equals("READABLE") && row.note().equals("PREVIEW_LIMIT"))partial++;
            else if(row.category().equals("READABLE"))read++;
            else unknown++;
        }
        if(resets>0)nodes.add(warning(t("resets",resets)));
        nodes.add(text(t("decoding",read,partial,fragment,unknown,encrypted,missing)));
        long owners=page.rows().stream().filter(row->!row.identity().confidence().equals("UNKNOWN")).count();
        long shown=visible.stream().filter(row->!row.identity().confidence().equals("UNKNOWN")).count();
        nodes.add(text(t("visible",visible.size(),page.rows().size(),shown,owners,s.mixedOwners())));
        if(visible.size()<page.rows().size())nodes.add(caption(t("filters")));
    }
}
