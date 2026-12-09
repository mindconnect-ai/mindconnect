package ai.mindconnect.webscraper;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class WebScraperOptionsTest {

    @Test
    void a_clone_keeps_whether_new_lines_are_removed_apart_from_whether_html_is() {
        WebScraperOptions options = new WebScraperOptions("https://a.example", new ArrayList<>(), false, true, true,
                new ArrayList<>(), new ArrayList<>(), false, true, false, false, false, null, false, 1);

        WebScraperOptions clone = options.clone("https://b.example");

        assertThat(clone.getUrl()).isEqualTo("https://b.example");
        assertThat(clone.isRemoveHtml()).isTrue();
        assertThat(clone.isRemoveNewLine()).isFalse();
    }

    @Test
    void a_failed_page_is_counted_as_failed_not_as_scraped() {
        WebScraperResults results = new WebScraperResults();

        results.addFailed(new ScrapedPage());

        assertThat(results.getPages()).isEmpty();
        assertThat(results.getFailedPages()).hasSize(1);
    }

    @Test
    void a_page_file_name_keeps_the_letters_of_its_url() {
        ScrapedPage page = new ScrapedPage();
        page.setUrl("https://example.com/index.html");

        assertThat(BaseWebScraperContext.getFileName(page)).contains("example.com_index");
    }
}
