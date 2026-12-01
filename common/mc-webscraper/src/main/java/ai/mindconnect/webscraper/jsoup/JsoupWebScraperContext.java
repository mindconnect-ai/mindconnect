package ai.mindconnect.webscraper.jsoup;

import ai.mindconnect.jackson.JsonMapperFactory;
import ai.mindconnect.webscraper.BaseWebScraperOptions;
import ai.mindconnect.webscraper.BaseWebScraperContext;

public class JsoupWebScraperContext extends BaseWebScraperContext {

    public JsoupWebScraperContext(BaseWebScraperOptions options, JsonMapperFactory json) {
        super(options, json);
    }
}
