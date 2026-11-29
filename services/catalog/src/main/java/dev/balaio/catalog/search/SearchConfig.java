package dev.balaio.catalog.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class SearchConfig {

    @Bean
    OpenSearchClient openSearchClient(@Value("${catalog.search.url}") String url, ObjectMapper json) {
        return new OpenSearchClient(url, json);
    }
}
