import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

import java.io.File;
import java.net.URI;
import java.net.http.*;
import java.util.*;

public class NotesChat {
    record Chunk(String source, String text) {}

    static final ObjectMapper JSON = new ObjectMapper();

    // Split every page into overlapping pieces of 150 words
    static List<Chunk> load(File pdf) throws Exception {
        List<Chunk> chunks = new ArrayList<>();
        try (PDDocument doc = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            for (int page = 1; page <= doc.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String[] all = stripper.getText(doc).trim().split("\\s+");
                for (int i = 0; i < all.length; i += 120) {
                    String text = String.join(" ",
                            Arrays.copyOfRange(all, i, Math.min(i + 150, all.length)));
                    if (!text.isBlank())
                        chunks.add(new Chunk(pdf.getName() + ", page " + page, text));
                }
            }
        }
        return chunks;
    }

    static JsonNode post(String path, Object payload) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:11434/api/" + path))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(payload)))
                .build();
        HttpResponse<String> response =
                HttpClient.newHttpClient().send(request, HttpResponse.BodyHandlers.ofString());
        if (response.statusCode() != 200) throw new RuntimeException(response.body());
        return JSON.readTree(response.body());
    }

    // Turn text into a list of numbers that represents its meaning
    static double[] embed(String text) throws Exception {
        JsonNode vector = post("embed", Map.of("model", "nomic-embed-text", "input", text))
                .get("embeddings").get(0);
        double[] result = new double[vector.size()];
        for (int i = 0; i < result.length; i++) result[i] = vector.get(i).asDouble();
        return result;
    }

    // Cosine similarity: closer to 1 means closer in meaning
    static double similarity(double[] a, double[] b) {
        double dot = 0, lengthA = 0, lengthB = 0;
        for (int i = 0; i < a.length; i++) {
            dot += a[i] * b[i];
            lengthA += a[i] * a[i];
            lengthB += b[i] * b[i];
        }
        return dot / Math.sqrt(lengthA * lengthB);
    }

    static String ask(String prompt) throws Exception {
        return post("generate", Map.of("model", "llama3.2", "prompt", prompt, "stream", false))
                .get("response").asText();
    }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.out.println("Give the path of at least one PDF.");
            return;
        }
        List<Chunk> chunks = new ArrayList<>();
        for (String path : args) chunks.addAll(load(new File(path)));

        System.out.println("Reading your notes...");
        Map<Chunk, double[]> vectors = new HashMap<>();
        for (Chunk c : chunks) vectors.put(c, embed("search_document: " + c.text()));

        Scanner in = new Scanner(System.in);
        while (true) {
            System.out.print("\nQuestion (or exit): ");
            if (!in.hasNextLine()) break;
            String question = in.nextLine().trim();
            if (question.equalsIgnoreCase("exit")) break;

            if (question.isEmpty()) continue;

            double[] query = embed("search_query: " + question);
            List<Chunk> found = chunks.stream()
                    .sorted(Comparator.comparingDouble(
                            (Chunk c) -> similarity(query, vectors.get(c))).reversed())
                    .limit(4)
                    .toList();
            if (found.isEmpty()) {
                System.out.println("No text found in the PDF.");
                continue;
            }
            StringBuilder prompt = new StringBuilder(
                    "Answer using only these notes. If the answer is not there, say you don't know.\n");
            for (Chunk c : found) prompt.append("\n[").append(c.source()).append("]\n").append(c.text()).append('\n');
            System.out.println(ask(prompt + "\nQUESTION: " + question));
            System.out.println("Sources: " + found.stream().map(Chunk::source).distinct().toList());
        }
    }
}
