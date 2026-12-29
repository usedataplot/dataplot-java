// mvn package -DskipTests
// DATAPLOT_KEY=dp_… DATAPLOT_HOST=https://… java -cp target/dataplot-java-0.1.1.jar example/Shop.java
import com.sun.net.httpserver.HttpServer;
import io.github.usedataplot.server.DataPlot;
import io.github.usedataplot.server.DataPlotOptions;
import io.github.usedataplot.server.Event;
import io.github.usedataplot.server.Who;
import java.net.InetSocketAddress;
import java.util.Map;

class Shop {
    public static void main(String[] args) throws Exception {
        DataPlot.initialize(
                new DataPlotOptions(System.getenv("DATAPLOT_KEY"), System.getenv("DATAPLOT_HOST"))
                        .debug(true));
        // Or the last events are lost.
        Runtime.getRuntime().addShutdownHook(new Thread(DataPlot::shutdown));

        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 3000), 0);
        server.createContext(
                "/",
                exchange -> {
                    // Use the ID of whoever is signed in here.
                    Who who =
                            Who.user("user_123")
                                    .ip(exchange.getRemoteAddress().getAddress().getHostAddress())
                                    .userAgent(exchange.getRequestHeaders().getFirst("User-Agent"));
                    String path = exchange.getRequestURI().getPath();
                    DataPlot.person(who)
                            .track(Event.named("Invoice opened").properties(Map.of("path", path)));
                    byte[] answer = "Recorded. The log shows when it is sent.\n".getBytes();
                    exchange.sendResponseHeaders(200, answer.length);
                    exchange.getResponseBody().write(answer);
                    exchange.close();
                });
        server.start();
        System.out.println("Open http://localhost:3000");
    }
}
