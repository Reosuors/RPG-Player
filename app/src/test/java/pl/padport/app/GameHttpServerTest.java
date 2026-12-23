package pl.padport.app;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import org.junit.Test;

public class GameHttpServerTest {
    private static String response(String method,int status,String reason) throws Exception {
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        GameHttpServer.writeError(out,method,status,reason);
        return out.toString(StandardCharsets.ISO_8859_1.name());
    }
    private static java.net.Socket connection(GameHttpServer server) throws Exception {
        java.net.URL origin=new java.net.URL(server.origin());
        java.net.Socket stream=new java.net.Socket(origin.getHost(),origin.getPort());
        stream.setSoTimeout(2000);return stream;
    }
    private static String request(java.net.Socket stream,GameHttpServer server) throws Exception {
        String url=new java.net.URL(server.url("__padport__/dialogue-ready")).getPath();
        stream.getOutputStream().write(("GET "+url+" HTTP/1.1\r\nHost: 127.0.0.1\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
        stream.getOutputStream().flush();
        java.io.BufferedReader reader=new java.io.BufferedReader(new java.io.InputStreamReader(stream.getInputStream(),StandardCharsets.US_ASCII));
        String status=reader.readLine();while(!reader.readLine().isEmpty()){}return status;
    }
    @Test public void exitClosesPooledSocketsAndReentryKeepsTheSaveOrigin() throws Exception {
        try(GameHttpServer first=new GameHttpServer(null,null,ignored->{},0);java.net.Socket pooled=connection(first)){
            assertTrue(request(pooled,first).startsWith("HTTP/1.1 200"));
            first.close();
            try{assertEquals(-1,pooled.getInputStream().read());}catch(java.net.SocketException expected){}
            try(GameHttpServer second=new GameHttpServer(null,null,ignored->{},new java.net.URL(first.origin()).getPort()); java.net.Socket reopened=connection(second)){
                assertEquals(first.origin(),second.origin());
                assertNotEquals(first.url("index.html"),second.url("index.html"));
                assertTrue(request(reopened,second).startsWith("HTTP/1.1 200"));
            }
        }
    }
    @Test public void geckoOriginDoesNotOverlapTheOldPackage() {
        for (String id : new String[]{"000000000000000000000000", "abcdefabcdefabcdefabcdef", "ffffffffffffffffffffffff"}) {
            int port = GameHttpServer.portFor(id);
            assertTrue(port >= 11000 && port < 20000);
            assertEquals(port, GameHttpServer.portFor(id));
        }
    }
    @Test public void missingFilesAreReal404sNotOkPages() throws Exception {
        // GeckoView: "200 Not found" made MZ decrypt a 9-byte body (RangeError in the Grinning Beast fight).
        String get=response("GET",404,"Not found");
        assertTrue(get,get.startsWith("HTTP/1.1 404 Not found\r\n"));
        assertTrue(get.contains("Content-Length: 9\r\n"));
        assertTrue(get.endsWith("\r\n\r\nNot found"));
    }
    @Test public void headProbesGetTheStatusWithoutABody() throws Exception {
        // The fs shim's existsSync() is a HEAD request: 404 must mean "missing".
        String head=response("HEAD",404,"Not found");
        assertTrue(head.startsWith("HTTP/1.1 404 "));
        assertTrue(head.endsWith("\r\n\r\n"));
        assertTrue(response("GET",403,"Forbidden").startsWith("HTTP/1.1 403 Forbidden\r\n"));
    }
}
