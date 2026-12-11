package ai.mindconnect.agent.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

@Controller
public class SpaController {

    /** The root lands in the chat — the admin sections are one click away. */
    @RequestMapping("/")
    public String root() {
        return "redirect:/chat";
    }

    @RequestMapping({
        "/chat",
        "/chat/**",
        "/admin",
        "/admin/agents",
        "/admin/agents/**",
        "/admin/tools",
        "/admin/tools/**",
        "/admin/skills",
        "/admin/skills/**",
        "/admin/sessions",
        "/admin/sessions/**",
        "/admin/llm-configs",
        "/admin/llm-configs/**",
        "/admin/migrations",
        "/admin/migrations/**"
    })
    public String spa() {
        return "forward:/index.html";
    }

    @RequestMapping("/auth/callback")
    public String authCallback() {
        return "forward:/index.html";
    }

    /** Spring does not map an extensionless path to a static .html file. */
    @RequestMapping("/login")
    public String loginPage() {
        return "forward:/login.html";
    }
}
