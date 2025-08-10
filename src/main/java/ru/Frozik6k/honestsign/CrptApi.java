package ru.Frozik6k.honestsign;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Base64;
import java.util.Deque;
import java.util.concurrent.TimeUnit;


public class CrptApi {
    public enum TypeDocument {
        LP_INTRODUCE_GOODS ("LP_INTRODUCE_GOODS");

        private String title;

        TypeDocument(String title) {
            this.title = title;
        }
        public String getTitle() {
            return title;
        }
    }

    public enum FormatDocument {
        MANUAL ("MANUAL");

        private String title;

        FormatDocument(String title) {
            this.title = title;
        }

        public String getTitle() {
            return title;
        }
    }

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;
    private final TimeUnit timeUnit;
    private final int requestLimit;
    private final Deque<Long> requestTimestamps = new ArrayDeque<>();
    private final Object lock = new Object();
    private final URI createDocumentUri;


    public CrptApi(TimeUnit timeUnit, int requestLimit) {
        this(timeUnit, requestLimit, HttpClient.newHttpClient(), URI.create("https://markirovka.demo.crpt.tech/lk/documents/create"));
    }

    public CrptApi(TimeUnit timeUnit, int requestLimit, HttpClient httpClient, URI createDocumentUri) {
        this.timeUnit = timeUnit;
        this.requestLimit = requestLimit;
        this.httpClient = httpClient;
        this.createDocumentUri = createDocumentUri;
        this.objectMapper = new ObjectMapper();
    }

    private static class DocumentRequest {
        public String document_format;
        public String product_document;
        public String signature;
        public String type;

        public DocumentRequest(String document_format, String product_document, String signature, String type) {
            this.document_format = document_format;
            this.product_document = product_document;
            this.signature = signature;
            this.type = type;
        }
    }

    public void createDocument(Object document, String signature) throws IOException, InterruptedException {

        waitForSlot();

        String documentBase64 = Base64.getEncoder().encodeToString(objectMapper.writeValueAsString(document).getBytes());

        DocumentRequest doc = new DocumentRequest(FormatDocument.MANUAL.getTitle(), documentBase64, signature, TypeDocument.LP_INTRODUCE_GOODS.getTitle());

        String json = objectMapper.writeValueAsString(doc);

        HttpRequest request = HttpRequest.newBuilder()
                .uri(createDocumentUri)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();

        try {
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() >= 400) {
                throw new IOException("Failed to create document. Status: " + response.statusCode() + " Body: " + response.body());
            }
        } catch (IOException e) {
            throw e;
        }
    }


    private void waitForSlot() throws InterruptedException {
        synchronized (lock) {
            long windowMillis = timeUnit.toMillis(1);
            long now = Instant.now().toEpochMilli();

            while (!requestTimestamps.isEmpty() && now - requestTimestamps.peekFirst() >= windowMillis) {
                requestTimestamps.removeFirst();
            }

            while (requestTimestamps.size() >= requestLimit) {
                long waitMillis = windowMillis - (now - requestTimestamps.peekFirst());
                if (waitMillis <= 0) break;
                lock.wait(waitMillis);
                now = Instant.now().toEpochMilli();

                while (!requestTimestamps.isEmpty() && now - requestTimestamps.peekFirst() >= windowMillis) {
                    requestTimestamps.removeFirst();
                }
            }

            // record current request
            requestTimestamps.addLast(Instant.now().toEpochMilli());
            lock.notifyAll();
        }
    }
}
