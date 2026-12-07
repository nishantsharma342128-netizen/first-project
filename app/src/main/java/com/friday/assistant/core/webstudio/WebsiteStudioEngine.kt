package com.friday.assistant.core.webstudio

import com.friday.assistant.core.ai.AiBrain
import com.friday.assistant.core.files.FileOperations
import com.friday.assistant.core.tools.ToolRegistry
import com.friday.assistant.data.local.dao.ProjectDao
import com.friday.assistant.data.local.entity.ProjectEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

/**
 * Website & Design Studio Engine.
 * Creates complete responsive HTML/CSS/JS websites, manages SEO metadata,
 * previews locally in WebView, and publishes to GitHub when configured & approved.
 */
class WebsiteStudioEngine(
    private val aiBrain: AiBrain,
    private val fileOps: FileOperations,
    private val projectDao: ProjectDao,
    private val toolRegistry: ToolRegistry
) {
    enum class SiteTemplate(val label: String) {
        LANDING_SAAS("Futuristic SaaS / App Landing"),
        PORTFOLIO("Developer Portfolio"),
        BLOG_EDITORIAL("Modern Tech Blog"),
        WEB_APP_TOOL("Interactive Web App")
    }

    suspend fun createWebsite(
        siteName: String,
        description: String,
        seoKeywords: String,
        template: SiteTemplate
    ): Result<ProjectEntity> = withContext(Dispatchers.IO) {
        val rootDir = fileOps.createProjectDir("web_$siteName")

        val aiPrompt = """
            Build a complete, responsive, single-page modern website (or clean multi-file index.html with inline modern CSS/JS) for:
            Name: $siteName
            Template style: ${template.label}
            Description: $description
            SEO Keywords: $seoKeywords
            Requirements:
            - Dark futuristic navy + cyan aesthetic or clean high-contrast SaaS typography.
            - Include proper <meta name="description"> and OpenGraph SEO tags.
            - Output ONLY complete valid HTML5 starting with <!DOCTYPE html>.
        """.trimIndent()

        val aiHtml = aiBrain.completeTaskPrompt(
            "You are FRIDAY Website & Design Studio. Emit complete valid HTML5 + CSS + JS with zero placeholders.",
            aiPrompt,
            taskCategory = "CODING",
            maxTokens = 3600
        )

        val indexHtml = aiHtml.fold(
            onSuccess = { extractHtml(it.content) },
            onFailure = { buildResponsiveTemplateHtml(siteName, description, seoKeywords, template) }
        )

        fileOps.writeProjectFile(rootDir, "index.html", indexHtml)
        fileOps.writeProjectFile(rootDir, "robots.txt", "User-agent: *\nAllow: /\n")
        fileOps.writeProjectFile(
            rootDir,
            "seo_manifest.json",
            """{"title":"$siteName","description":"${description.replace("\"", "'")}","keywords":"$seoKeywords"}"""
        )

        val project = ProjectEntity(
            id = UUID.randomUUID().toString(),
            name = siteName,
            type = "WEBSITE",
            rootPath = rootDir.absolutePath,
            description = description
        )
        projectDao.upsert(project)
        Result.success(project)
    }

    suspend fun publishToGitHub(project: ProjectEntity, repoFullName: String): Result<String> {
        val githubTool = toolRegistry.get("github_api")
            ?: return Result.failure(IllegalStateException("GitHub integration tool unavailable."))
        val indexFile = File(project.rootPath, "index.html")
        if (!indexFile.exists()) return Result.failure(IllegalStateException("index.html not found."))
        val res = githubTool.execute(
            mapOf(
                "op" to "put_file",
                "repo" to repoFullName,
                "path" to "index.html",
                "content" to indexFile.readText(),
                "message" to "Publish ${project.name} from FRIDAY Website Studio"
            )
        )
        return if (res.success) Result.success(res.output) else Result.failure(IllegalStateException(res.output))
    }

    private fun extractHtml(raw: String): String {
        val idx = raw.indexOf("<!DOCTYPE", ignoreCase = true).takeIf { it >= 0 } ?: raw.indexOf("<html", ignoreCase = true)
        if (idx >= 0) {
            val end = raw.lastIndexOf("</html>", ignoreCase = true)
            if (end > idx) return raw.substring(idx, end + 7)
        }
        return raw.replace("```html", "").replace("```", "").trim()
    }

    fun buildResponsiveTemplateHtml(
        siteName: String,
        description: String,
        seoKeywords: String,
        template: SiteTemplate
    ): String = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
          <meta charset="UTF-8" />
          <meta name="viewport" content="width=device-width, initial-scale=1.0" />
          <title>$siteName — ${template.label}</title>
          <meta name="description" content="${description.replace("\"", "'")}" />
          <meta name="keywords" content="${seoKeywords.replace("\"", "'")}" />
          <style>
            :root { --bg:#050814; --card:#0E1730; --cyan:#00E5FF; --purple:#8C52FF; --text:#F2F7FF; --muted:#9EB2D4; }
            *{box-sizing:border-box;margin:0;padding:0}
            body{font-family:system-ui,-apple-system,sans-serif;background:radial-gradient(circle at top,#12224d,var(--bg));color:var(--text);line-height:1.6;min-height:100vh}
            header{padding:24px 8%;display:flex;justify-content:space-between;align-items:center;border-bottom:1px solid #1E2E58}
            .brand{font-weight:800;font-size:1.3rem;color:var(--cyan);letter-spacing:1px}
            .hero{padding:72px 8%;text-align:center;max-width:900px;margin:auto}
            .badge{display:inline-block;padding:6px 14px;border:1px solid #00E5FF55;border-radius:999px;color:var(--cyan);font-size:0.85rem;margin-bottom:18px;background:#00E5FF14}
            h1{font-size:clamp(2rem,5vw,3.4rem);margin-bottom:18px;background:linear-gradient(90deg,#F2F7FF,#00E5FF);-webkit-background-clip:text;-webkit-text-fill-color:transparent}
            p{color:var(--muted);font-size:1.05rem;margin-bottom:28px}
            .cta{display:inline-block;padding:14px 28px;border-radius:12px;background:linear-gradient(135deg,var(--cyan),var(--purple));color:#040711;font-weight:700;text-decoration:none}
            .grid{display:grid;grid-template-columns:repeat(auto-fit,minmax(230px,1fr));gap:18px;padding:30px 8% 70px}
            .card{background:var(--card);border:1px solid #263B6E;border-radius:18px;padding:24px}
            .card h3{color:var(--cyan);margin-bottom:8px}
            footer{text-align:center;padding:28px;color:var(--muted);border-top:1px solid #1E2E58;font-size:0.9rem}
          </style>
        </head>
        <body>
          <header><div class="brand">$siteName</div><div>${template.label}</div></header>
          <section class="hero">
            <div class="badge">Built with FRIDAY Website Studio</div>
            <h1>$siteName</h1>
            <p>$description</p>
            <a href="#features" class="cta">Explore Features</a>
          </section>
          <section id="features" class="grid">
            <div class="card"><h3>Smart Architecture</h3><p>Responsive mobile-first layout engineered for speed and clarity.</p></div>
            <div class="card"><h3>SEO Optimized</h3><p>Configured metadata, robots.txt, and semantic structure for search discovery.</p></div>
            <div class="card"><h3>Ready to Publish</h3><p>Edit files directly or push straight to GitHub from FRIDAY OS.</p></div>
          </section>
          <footer>© 2026 $siteName • Crafted in FRIDAY Website &amp; Design Studio</footer>
        </body>
        </html>
    """.trimIndent()
}
