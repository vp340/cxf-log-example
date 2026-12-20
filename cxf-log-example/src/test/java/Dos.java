import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

public class Dos {
    public static void main(String[] args) throws InterruptedException {
        while(true){
            System.out.println("ciao comincio");
            // Configurazione dei parametri del test
            String url = "http://localhost:8080/example/cxf/ExampleService_v1";
            int parallelThreads = 25;      // Livello di parallelismo (numero di thread simultanei)
            int totalRequests = 100;      // Numero totale di richieste da inviare

            String soapBody = "<soapenv:Envelope xmlns:soapenv=\"http://schemas.xmlsoap.org/soap/envelope/\" xmlns:v1=\"http://ws.schema/example/v1\">\n" +
                    "   <soapenv:Header/>\n" +
                    "   <soapenv:Body>\n" +
                    "      <v1:plutoRequest>\n" +
                    "         <v1:requestNumber>4</v1:requestNumber>\n" +
                    "         <v1:pippo>Z2ZkZ2RmZw==</v1:pippo>\n" +
                    "      </v1:plutoRequest>\n" +
                    "   </soapenv:Body>\n" +
                    "</soapenv:Envelope>";

            // Metriche thread-safe per il report
            LongAdder totalLatencyMs = new LongAdder();
            LongAdder completedRequests = new LongAdder();
            LongAdder failedRequests = new LongAdder();
            AtomicLong minLatencyMs = new AtomicLong(Long.MAX_VALUE);
            AtomicLong maxLatencyMs = new AtomicLong(0);

            // Due executor separati: uno per i worker e uno per la gestione interna di rete di HttpClient
            ExecutorService workerExecutor = Executors.newFixedThreadPool(parallelThreads);
            ExecutorService httpInternalExecutor = Executors.newCachedThreadPool();

            HttpClient client = HttpClient.newBuilder()
                    .executor(httpInternalExecutor)
                    .build();

            System.out.println("Avvio dello stress test su: " + url);
            System.out.println("Parallelismo: " + parallelThreads + " thread | Richieste totali: " + totalRequests);

            long startTime = System.currentTimeMillis();

            // Sottomissione dei task asincroni
            for (int i = 0; i < totalRequests; i++) {
                final int index = i + 1;
                if (index % 100 == 0) {
                    Thread.sleep(500); // Mezzo secondo di respiro per l'OS
                }

                workerExecutor.submit(() -> {
                    long reqStart = System.nanoTime();
                    try {
                        String uuid = UUID.randomUUID().toString();
                        HttpRequest request = HttpRequest.newBuilder()
                                .uri(URI.create(url))
                                .header("Content-Type", "text/xml; charset=utf-8")
                                .header("tracking", uuid)
                                .POST(HttpRequest.BodyPublishers.ofString(soapBody))
                                .build();

                        HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

                        // Calcolo tempo della singola richiesta in millisecondi
                        long reqDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reqStart);

                        // Aggiornamento metriche
                        completedRequests.increment();
                        totalLatencyMs.add(reqDurationMs);
                        minLatencyMs.accumulateAndGet(reqDurationMs, Math::min);
                        maxLatencyMs.accumulateAndGet(reqDurationMs, Math::max);

                        int statusCode = response.statusCode();
                        String responseBody = response.body();

                        System.out.printf("[Richiesta %d] Status: %d | Tempo: %d ms | %s | %s\n", index, statusCode, reqDurationMs, uuid, responseBody);

                        if (responseBody != null && responseBody.contains("Too few bytes returned by the publisher")) {
                            System.err.println("\n" + "!".repeat(60));
                            System.err.println("!!! MEGA ALERT: TROVATO 'PIPPO' NELLA RISPOSTA " + index + " !!!");
                            System.err.println("!".repeat(60) + "\n");
                        } else if (responseBody != null && (responseBody.toLowerCase().contains("timeout") || responseBody.toLowerCase().contains("could not send"))) {
                            System.err.println("\n" + "!".repeat(60));
                            System.err.println("!!! MEGA ALERT: TROVATO 'TIMEOUT' NELLA RISPOSTA " + index + " !!!");
                            System.err.println("!".repeat(60) + "\n");
                        }

                    } catch (Exception e) {
                        failedRequests.increment();
                        long reqDurationMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - reqStart);
                        System.err.printf("[Richiesta %d] Errore dopo %d ms: %s\n", index, reqDurationMs, e.getMessage());
                    }
                });
            }

            // Chiusura controllata dei worker al termine della sottomissione
            workerExecutor.shutdown();
            try {
                if (workerExecutor.awaitTermination(5, TimeUnit.MINUTES)) {
                    long totalDuration = System.currentTimeMillis() - startTime;
                    long successCount = completedRequests.sum();
                    long failCount = failedRequests.sum();
                    double avgLatency = successCount > 0 ? (double) totalLatencyMs.sum() / successCount : 0.0;
                    long min = successCount > 0 ? minLatencyMs.get() : 0;
                    long max = successCount > 0 ? maxLatencyMs.get() : 0;

                    // Stampa del report finale
                    System.out.println("\n" + "=".repeat(50));
                    System.out.println("REPORT FINALE STRESS TEST");
                    System.out.println("=".repeat(50));
                    System.out.printf("Tempo totale esecuzione : %d ms\n", totalDuration);
                    System.out.printf("Richieste completate    : %d / %d (Fallite: %d)\n", successCount, totalRequests, failCount);
                    System.out.printf("Tempo Minimo (Min)      : %d ms\n", min);
                    System.out.printf("Tempo Massimo (Max)     : %d ms\n", max);
                    System.out.printf("Tempo Medio (Avg)       : %.2f ms\n", avgLatency);
                    System.out.println("=".repeat(50));
                } else {
                    System.err.println("Il test ha superato il tempo massimo di attesa (timeout).");
                }
            } catch (InterruptedException e) {
                System.err.println("Attesa interrotta: " + e.getMessage());
                Thread.currentThread().interrupt();
            } finally {
                client.close();
                httpInternalExecutor.shutdown();
            }
            System.out.println("Dormo 130 secondi");
            Thread.sleep(130000);
        }
    }
}
