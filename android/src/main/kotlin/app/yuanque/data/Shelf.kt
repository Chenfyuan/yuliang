package app.yuanque.data

import app.yuliang.model.Provider
import app.yuliang.net.YuliangApi
import app.yuliang.parse.Region

/** “添加账户”里分的几组。 */
enum class Aisle { PLAN, BALANCE, RELAY, TOOL }

/** 一家服务的一个版本：Key 发给谁，去哪里拿 Key。网页都是官方文档里给的地址。 */
class Counter(val region: Region, val host: String, val page: String)

/**
 * 手机拿 Key 就能查的一家服务。界面上的顺序就是 [Shelf.all] 里的顺序，常用的在前。
 * [also] 是搜索时也认的别的叫法。[limited] 是能建只读的，直接教用户建那一种，[token] 是它不叫 Key、叫令牌；
 * 不是 [limited] 的，这个 Key 也能花余额，页面上要写明。
 */
class Goods(val provider: Provider, val aisle: Aisle, vararg val counters: Counter, val also: String = "", val token: Boolean = false, val limited: Boolean = token, /** 官方没有公开说明接口。 */ val unpublished: Boolean = false)

object Shelf {
    private fun one(host: String, page: String) = Counter(Region.CHINA, host, page)
    private fun cn(host: String, page: String) = Counter(Region.CHINA, host, page)
    private fun global(host: String, page: String) = Counter(Region.GLOBAL, host, page)

    val all: List<Goods> = listOf(
        // 官方说的预先填好的写法：docs.github.com/en/authentication/keeping-your-account-and-data-secure/managing-your-personal-access-tokens
        Goods(Provider.COPILOT, Aisle.PLAN, one("api.github.com", "https://github.com/settings/personal-access-tokens/new?name=Yuanque&description=Read-only%20Copilot%20usage&expires_in=366&plan=read"), token = true),
        Goods(Provider.GLM, Aisle.PLAN, cn("open.bigmodel.cn", "https://bigmodel.cn/apikey/coding-plan-per"), global("api.z.ai", "https://z.ai/manage-apikey/apikey-list"), also = "智谱 zhipu z.ai bigmodel chatglm", unpublished = true),
        Goods(Provider.KIMI_CODE, Aisle.PLAN, cn("api.kimi.com", "https://www.kimi.com/code/console"), global("api.kimi.ai", "https://www.kimi.ai/code/console"), also = "月之暗面 moonshot 会员", unpublished = true),
        Goods(Provider.MINIMAX, Aisle.PLAN, cn("api.minimax.cn", "https://platform.minimax.cn/console/plan"), global("api.minimax.io", "https://platform.minimax.io/console/plan"), also = "海螺 hailuo"),
        Goods(Provider.MIMO, Aisle.PLAN, one("token-plan-cn.xiaomimimo.com", "https://mimo.mi.com/platform/console/plan-manage"), also = "小米 xiaomi"),
        Goods(Provider.OLLAMA, Aisle.PLAN, one("ollama.com", "https://ollama.com/settings/keys")),
        Goods(Provider.NANO_GPT, Aisle.PLAN, one("nano-gpt.com", "https://nano-gpt.com/settings#management-api-tokens"), also = "nano-gpt nano gpt", token = true),

        Goods(Provider.DEEPSEEK, Aisle.BALANCE, one("api.deepseek.com", "https://platform.deepseek.com/api_keys"), also = "深度求索"),
        Goods(Provider.OPENROUTER, Aisle.BALANCE, one("openrouter.ai", "https://openrouter.ai/keys")),
        Goods(Provider.MOONSHOT, Aisle.BALANCE, cn("api.moonshot.cn", "https://platform.kimi.com/console/api-keys"), global("api.moonshot.ai", "https://platform.kimi.ai/console/api-keys"), also = "月之暗面 moonshot 开放平台"),
        // 国内版的余额接口 2026-08-14 停了（docs.siliconflow.cn/docs/release-notes/overview），国际版的说明里还在
        Goods(Provider.SILICONFLOW, Aisle.BALANCE, global("api.siliconflow.com", "https://cloud.siliconflow.com/account/ak"), also = "硅基流动 siliconflow guiji"),
        Goods(Provider.STEPFUN, Aisle.BALANCE, cn("api.stepfun.com", "https://platform.stepfun.com/interface-key"), global("api.stepfun.ai", "https://platform.stepfun.ai/interface-key"), also = "阶跃星辰 stepfun jieyue"),
        Goods(Provider.PPIO, Aisle.BALANCE, one("api.ppio.com", "https://ppio.com/settings/key-management"), also = "派欧云 paiou"),
        Goods(Provider.NOVITA, Aisle.BALANCE, one("api.novita.ai", "https://novita.ai/settings/key-management")),
        Goods(Provider.VERCEL, Aisle.BALANCE, one("ai-gateway.vercel.sh", "https://vercel.com/d?to=%2F%5Bteam%5D%2F%7E%2Fai-gateway%2Fapi-keys&title=AI+Gateway+API+Keys"), also = "ai gateway"),
        Goods(Provider.DEEPINFRA, Aisle.BALANCE, one("api.deepinfra.com", "https://deepinfra.com/dash/keys"), limited = true),
        // 没有只读的 Key，用官方的网页登录，见 [Door]
        Goods(Provider.KILO, Aisle.BALANCE, one("ai-gateway.kilo.ai", "https://app.kilo.ai/"), also = "kilo code", limited = true),
        Goods(Provider.POE, Aisle.BALANCE, one("api.poe.com", "https://poe.com/api/keys")),

        // 网址由用户填，没有固定的
        Goods(Provider.NEW_API, Aisle.RELAY, one("", ""), also = "中转站 one api oneapi newapi relay"),
        Goods(Provider.APIYI, Aisle.RELAY, one("api.apiyi.com", "https://api.apiyi.com/account/profile"), also = "api易 中转站 relay", token = true),

        Goods(Provider.FIRECRAWL, Aisle.TOOL, one("api.firecrawl.dev", "https://www.firecrawl.dev/app/api-keys"), also = "抓取 网页 crawl scrape"),
    )

    /** 手机没有官方办法查的两家，和它们自己的用量页。网址见 support.claude.com/en/articles/9797557 和 developers.openai.com/cookbook/articles/sign-in-with-chatgpt。 */
    val official = mapOf(Provider.CLAUDE_CODE to "https://claude.ai/settings/usage", Provider.CODEX to "https://chatgpt.com/settings/usage")

    fun of(provider: Provider): Goods = all.first { it.provider == provider }

    /** 手机能自己查的服务。备份可能是别的版本做的，里面有不认识的就跳过。 */
    fun sells(provider: Provider): Boolean = all.any { it.provider == provider }

    /** 填的是只读令牌，不叫 Key。 */
    fun token(provider: Provider): Boolean = all.any { it.provider == provider && it.token }

    /** 不填 Key，用官方的网页登录。 */
    fun login(provider: Provider): Boolean = Door.of(provider) != null

    /** 能选哪几版。国内版和国际版账号不通的，要让用户自己选；只有一个的不用选。 */
    fun regions(provider: Provider): List<Region> = of(provider).counters.map { it.region }

    /** Key 发给谁。和真正去问的地址对不对得上，测试里会查。[site] 是用户自己填的中转站。 */
    fun host(provider: Provider, region: Region, site: String? = null): String =
        if (site != null) site.substringAfter("://") else of(provider).counters.let { all -> all.firstOrNull { it.region == region } ?: all.first() }.host

    /** 用户填的中转站网址：只留协议、域名和端口，没写协议的当 https。填得不对就是空的；公网上不加密的也不行。 */
    fun site(text: String): String? {
        val full = text.trim().let { if (it.contains("://")) it else "https://$it" }
        val origin = Regex("^(https?://[^/?#\\s@]+)", RegexOption.IGNORE_CASE).find(full)?.value?.lowercase() ?: return null
        return origin.takeIf { YuliangApi.check(it) == null && ('.' in it.substringAfter("://") || "localhost" in it) }
    }
}
