package android.webkit;
public class ConsoleMessage {
    private final String msg;
    public ConsoleMessage(String msg) { this.msg = msg; }
    public String message() { return msg; }
    public int lineNumber() { return 0; }
    public String sourceId() { return ""; }
}
