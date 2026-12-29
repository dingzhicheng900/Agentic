package com.dzc.knowledge.operate.vector;

import com.dzc.knowledge.description.Restaurant;
import com.dzc.knowledge.description.RestaurantRepository;
import com.dzc.knowledge.template.DescriptionTemplate;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.document.Document;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.VectorStore;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

@Service
@Slf4j
public class RestaurantIndex {
    private final ObjectProvider<VectorStore> store;
    private final RestaurantRepository restaurants;

    public RestaurantIndex(ObjectProvider<VectorStore> store, RestaurantRepository restaurants) {
        this.store = store;
        this.restaurants = restaurants;
    }

    public int refresh(String cuisine) {
        long cursor = 0;
        int total = 0;
        while (true) {
            List<Restaurant> page = restaurants.page(cuisine, cursor);
            if (page.isEmpty()) {
                return total;
            }
            // PgVectorStore 按主键 UPSERT，同一门店更新向量和正文。
            store.getObject().add(page.stream().map(RestaurantIndex::document).toList());
            cursor = page.getLast().id();
            total += page.size();
        }
    }

    static Document document(Restaurant shop) {
        String id = UUID.nameUUIDFromBytes(Long.toString(shop.id()).getBytes(StandardCharsets.UTF_8)).toString();
        return new Document(id, DescriptionTemplate.render(shop), Map.of("restaurant_id", shop.id()));
    }

    public record Matches(Map<Long, Double> scores, boolean failed) {}

    public Matches search(String preference, List<Restaurant> eligible) {
        if (preference == null || eligible.isEmpty()) {
            return new Matches(Map.of(), false);
        }
        try {
            Map<Long, String> current = new LinkedHashMap<>();
            eligible.forEach(s -> current.put(s.id(), DescriptionTemplate.render(s)));
            Map<Long, Double> scores = new LinkedHashMap<>();
            List<Document> hits = store.getObject().similaritySearch(
                    SearchRequest.builder().query(preference).topK(10).build());
            for (Document hit : hits) {
                long id = Long.parseLong(hit.getMetadata().get("restaurant_id").toString());
                if (current.containsKey(id) && current.get(id).equals(hit.getText()) && hit.getScore() != null) {
                    scores.put(id, hit.getScore());
                }
            }
            return new Matches(scores, false);
        } catch (RuntimeException ex) {
            log.warn("偏好向量检索失败 type={}", ex.getClass().getSimpleName());
            return new Matches(Map.of(), true);
        }
    }
}
