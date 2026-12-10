package ai.mindconnect.webscraper;


public interface WebScraperListener {
    void onScrapedPage(ScrapedPage page);
    void onFailedScrapedPage(ScrapedPage page);
    default void onFinished(WebScraperResults result) {
    }
}
