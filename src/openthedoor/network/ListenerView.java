package openthedoor.network;

import openthedoor.capture.CaptureStats;

public record ListenerView(ListenerConfig config, State state,int port,String session,long started,String error,
                           CaptureStats stats,long received,long sent,long bytesIn,long bytesOut,
                           double rateIn,double rateOut,boolean recording) {}
