package openthedoor.network;

public enum Transport {
    TCP, UDP, HTTP, HTTPS, WS, WSS;
    public boolean secure(){return this==HTTPS || this==WSS;}
    public boolean websocket(){return this==WS || this==WSS;}
    public boolean http(){return this==HTTP || this==HTTPS;}
}
