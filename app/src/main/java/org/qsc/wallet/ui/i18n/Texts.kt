package org.qsc.wallet.ui.i18n

import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import java.util.Locale

/** Interface languages offered in Settings. */
enum class AppLanguage(val id: String, val labelKey: String) {
    SYSTEM("system", "Follow system"),
    ENGLISH("en", "English"),
    CHINESE("zh", "简体中文");

    companion object {
        fun fromId(id: String?): AppLanguage =
            entries.firstOrNull { it.id.equals(id, ignoreCase = true) } ?: SYSTEM

        fun systemLanguage(): AppLanguage =
            if (Locale.getDefault().language.equals("zh", ignoreCase = true)) CHINESE else ENGLISH
    }
}

/**
 * Small text table. The English text is the key, so an English build needs no table.
 * Chinese entries are added once and reused at every call site.
 */
class Texts(private val table: Map<String, String>) {
    fun get(key: String, vararg args: Any?): String {
        val pattern = table[key] ?: key
        if (args.isEmpty()) return pattern
        return try {
            String.format(pattern, *args)
        } catch (_: Exception) {
            pattern
        }
    }
}

val EnglishTexts = Texts(emptyMap())

val ChineseTexts = Texts(
    mapOf(
        // Navigation and common words.
        "Wallet" to "钱包",
        "Settings" to "设置",
        "Back" to "返回",
        "Dismiss" to "关闭",
        "Cancel" to "取消",
        "Done" to "完成",
        "Copy" to "复制",
        "Share" to "分享",
        "Paste" to "粘贴",
        "Language" to "语言",
        "Follow system" to "跟随系统",
        "System" to "跟随系统",

        // Home screen.
        "QSC Wallet" to "QSC 钱包",
        "Refresh" to "刷新",
        "Send" to "发送",
        "Receive" to "收款",
        "Spendable balance" to "可用余额",
        "Syncing…" to "同步中…",
        "Synced" to "已同步",
        "Node syncing" to "节点同步中",
        "Offline" to "离线",
        "Staked" to "已质押",
        "Pending reward" to "待领奖励",
        "Block height %,d" to "区块高度 %,d",
        "Recent activity" to "最近活动",
        "No transactions yet." to "暂无交易。",
        "Send or receive QSC to see activity here." to "发送或接收 QSC 后，记录会显示在这里。",
        "Signed on this device. Keys never leave it." to "在本机签名。私钥不会离开本机。",
        "Address copied" to "地址已复制",
        "Copy address" to "复制地址",
        "Received" to "收款",
        "Sent" to "付款",
        "QSC transfer" to "QSC 转账",
        "Pending" to "待确认",
        "just now" to "刚刚",
        "%d min ago" to "%d 分钟前",
        "%d h ago" to "%d 小时前",
        "%d d ago" to "%d 天前",

        // Receive screen.
        "Receive QSC" to "接收 QSC",
        "Your address" to "你的地址",
        "Address QR code" to "地址二维码",
        "%s account" to "%s 账户",
        "Share address" to "分享地址",
        "Only send QSC to this address. The address is a 64-byte hash of the post-quantum public key, with a QIP-55 display checksum." to
            "只向此地址发送 QSC。该地址是后量子公钥的 64 字节哈希，带有 QIP-55 显示校验。",

        // Send screen.
        "Send QSC" to "发送 QSC",
        "From" to "从",
        "Available %s QSC" to "可用 %s QSC",
        "Recipient address" to "收款地址",
        "Amount (QSC)" to "金额（QSC）",
        "MAX" to "最大",
        "Fee (QSC, optional)" to "手续费（QSC，可选）",
        "Leave empty to let the node apply the network minimum." to "留空则由节点使用网络最低手续费。",
        "Enter a valid QSC address." to "请输入有效的 QSC 地址。",
        "Enter a valid amount with at most 9 decimals." to "请输入有效金额，最多 9 位小数。",
        "Enter an amount greater than zero." to "请输入大于零的金额。",
        "Enter a valid fee with at most 9 decimals." to "请输入有效手续费，最多 9 位小数。",
        "The balance does not cover the amount and fee." to "余额不足以支付金额和手续费。",
        "Sending…" to "发送中…",
        "Review transaction" to "检查交易",
        "Signing uses %s on this device. The secret key is never sent to the node." to
            "本机使用 %s 签名。私钥不会发送给节点。",
        "Confirm transfer" to "确认转账",
        "To" to "收款方",
        "Amount" to "金额",
        "Fee" to "手续费",
        "Total" to "合计",
        "Network minimum" to "网络最低",
        "This action cannot be undone." to "此操作无法撤销。",
        "Sign & send" to "签名并发送",
        "Transaction submitted" to "交易已提交",
        "The node accepted the transaction." to "节点已接受该交易。",
        "Transaction hash" to "交易哈希",
        "Transaction submitted. It is pending until it is included in a block." to
            "交易已提交。在被打包进区块之前，它处于待确认状态。",

        // Settings screen.
        "Network" to "网络",
        "Node gRPC endpoint" to "节点 gRPC 地址",
        " Save and refresh" to " 保存并刷新",
        "Height: %s" to "高度：%s",
        "Not synced" to "未同步",
        "Network: %s" to "网络：%s",
        "Address" to "地址",
        "Scheme" to "签名方案",
        "Addresses in wallet" to "钱包内地址数",
        "Export encrypted backup" to "导出加密备份",
        "Erase wallet from this phone" to "从此手机删除钱包",
        "Security" to "安全",
        "Secret keys are stored in an app-private file encrypted with a non-exportable Android Keystore key." to
            "私钥保存在应用私有文件中，由不可导出的 Android Keystore 密钥加密。",
        "Transactions are signed on this device with %s. Screenshots are blocked in the app." to
            "交易由本机使用 %s 签名。应用内禁止截屏。",
        "The node sees your address and transactions. Use your own node for best privacy." to
            "节点可以看到你的地址和交易。为获得最佳隐私，请使用自己的节点。",
        "About" to "关于",
        "App version" to "应用版本",
        "Chain" to "区块链",
        "Unit" to "单位",
        "Erase this wallet?" to "删除此钱包？",
        "The local wallet is deleted. Funds stay on chain. Without an exported backup you cannot spend them again." to
            "本机钱包将被删除。资金仍在链上。如果没有导出的备份，这些资金将无法使用。",
        "Erase" to "删除",
        "Encrypted wallet exported" to "加密钱包已导出",
        "Could not write the file" to "无法写入文件",
        "The file is a QSC wallet.json. The same passphrase opens it in the node CLI or the web wallet." to
            "该文件是 QSC wallet.json。用同一口令可在节点命令行或网页钱包中打开。",
        "Passphrase (8+ characters)" to "口令（至少 8 个字符）",
        "Repeat passphrase" to "再次输入口令",
        "Use at least 8 characters." to "至少使用 8 个字符。",
        "The passphrases do not match." to "两次口令不一致。",
        "The export failed." to "导出失败。",
        "Export" to "导出",
        "Sign out" to "退出登录",
        "Sign out?" to "退出登录？",
        "The wallet stays on this device. You can open it again with Open saved wallet." to
            "钱包仍保存在本设备。你可以用“打开已保存的钱包”再次打开。",
        "You are signed out. The wallet stays on this device." to "已退出登录。钱包仍保存在本设备。",
        "Wallet on this device" to "本设备上的钱包",
        "Open saved wallet" to "打开已保存的钱包",
        "Text switches at once. Node error messages stay in English." to "文字立即切换。节点的错误信息仍为英文。",

        // Onboarding screen.
        "The saved wallet cannot be opened" to "无法打开已保存的钱包",
        "Erase the local wallet file first, then restore it from an encrypted backup." to
            "请先删除本机钱包文件，然后用加密备份恢复。",
        "Erase local wallet" to "删除本机钱包",
        "Create a wallet" to "创建钱包",
        "The key is generated on this device. No server sees it." to "密钥在本机生成。任何服务器都看不到。",
        "Create %s wallet" to "创建 %s 钱包",
        "Import a wallet" to "导入钱包",
        "Open a wallet.json from the QSC node or web wallet. Encrypted files need their passphrase." to
            "打开来自 QSC 节点或网页钱包的 wallet.json。加密文件需要口令。",
        "Choose wallet file" to "选择钱包文件",
        "Keys are stored with the Android Keystore" to "密钥由 Android Keystore 保存",
        "Protect your phone and keep an exported backup. Losing both the device and the backup loses the funds." to
            "保护好手机，并保留导出的备份。设备与备份同时丢失，资金将无法找回。",
        "Open %s" to "打开 %s",
        "wallet file" to "钱包文件",
        "Leave the passphrase empty if this wallet file is not encrypted." to "如果钱包文件未加密，请将口令留空。",
        "Wallet passphrase" to "钱包口令",
        "Import" to "导入",
        "Erase local wallet?" to "删除本机钱包？",
        "This deletes the wallet file on this phone. Funds stay on chain and can be restored only from a backup." to
            "这会删除本机钱包文件。资金仍在链上，只能通过备份恢复。",
        "Quantum Safe Coin" to "Quantum Safe Coin",

        // Signature scheme notes.
        "Recommended for daily use. Smallest ML-DSA keys and fastest signing." to
            "推荐日常使用。ML-DSA 密钥最小，签名最快。",
        "Higher ML-DSA security level. Larger keys and signatures." to "更高的 ML-DSA 安全级别。密钥和签名更大。",
        "Highest ML-DSA security level. Largest ML-DSA keys." to "最高的 ML-DSA 安全级别。ML-DSA 密钥最大。",
        "Hash-based, critical-use scheme. Very slow signing and a 29 KB signature." to
            "基于哈希的极高安全方案。签名很慢，签名约 29 KB。",

        // View model messages.
        "Creating %s keys…" to "正在生成 %s 密钥…",
        "Wallet created. Export an encrypted backup now." to "钱包已创建。请立即导出加密备份。",
        "Wallet created. Write down your 24-word recovery phrase." to "钱包已创建。请抄下你的 24 个助记词。",
        "Restoring wallet…" to "正在恢复钱包…",
        "Wallet restored." to "钱包已恢复。",
        "A recovery phrase must have 24 words." to "助记词必须为 24 个单词。",
        "The recovery phrase checksum is not valid." to "助记词校验无效。",
        "The recovery phrase is not valid." to "助记词无效。",
        "Key index must be between 0 and 4294967295" to "密钥索引必须在 0 到 4294967295 之间",
        "Your 24-word recovery phrase" to "你的 24 个助记词",
        "I wrote the words down" to "我已抄下这些单词",
        "Check your recovery phrase" to "核对你的助记词",
        "Enter the words at these positions from your recovery phrase." to "请输入助记词中以下位置的单词。",
        "Word %d" to "第 %d 个单词",
        "The words do not match. Check your paper and try again." to "单词不匹配。请核对纸张后重试。",
        "Show words again" to "再看一次助记词",
        "Check" to "核对",
        "Quit" to "退出",
        "Wallet creation cancelled. No wallet was saved." to "已取消创建钱包。未保存钱包。",
        "Write these words on paper and keep them offline. Anyone with these words can take your coins. Never share them or store them in a screenshot." to
            "请把这些单词抄在纸上并离线保存。任何人得到这些单词就能取走你的币。切勿分享，也不要用截图保存。",
        "Write these words on paper and keep them offline. Anyone with these words can take your coins. If you used a BIP39 passphrase, keep it too." to
            "请把这些单词抄在纸上并离线保存。任何人得到这些单词就能取走你的币。如果你使用了 BIP39 口令，也要一并保存。",
        "A new 24-word recovery phrase is made on this device. The key never leaves your phone." to
            "新的 24 个助记词在本机生成。密钥不会离开你的手机。",
        "Restore from recovery phrase" to "用助记词恢复",
        "Enter your 24 BIP39 words. Use the same scheme, key index, and BIP39 passphrase that the wallet was created with." to
            "输入你的 24 个 BIP39 单词。请使用创建钱包时相同的签名方案、密钥索引和 BIP39 口令。",
        "Enter 24 words" to "输入 24 个单词",
        "Restore from 24 words" to "用 24 个单词恢复",
        "24-word recovery phrase" to "24 个助记词",
        "Key index" to "密钥索引",
        "BIP39 passphrase (optional)" to "BIP39 口令（可选）",
        "Restore" to "恢复",
        "Type each word or pick one of the three suggestions." to "输入每个单词，或从三个建议中选择。",
        "Word %d is not in the BIP39 word list." to "第 %d 个单词不在 BIP39 词表中。",
        "%d of 24 words" to "已输入 %d / 24 个单词",
        "Phrase is valid." to "助记词有效。",
        "Choose a word" to "选择单词",
        "No matching word." to "没有匹配的单词。",
        "Show recovery phrase" to "显示助记词",
        "Importing wallet…" to "正在导入钱包…",
        "Wallet imported." to "钱包已导入。",
        "Signing and sending…" to "正在签名并发送…",
        "Transaction submitted." to "交易已提交。",
        "Node updated." to "节点已更新。",
        "Something went wrong. Try again." to "出错了。请重试。",
        "Wallet created. Keep your recovery phrase safe." to "钱包已创建。请妥善保管助记词。",
        "Unlock to show the recovery phrase" to "解锁后显示助记词",
        "This node connection is not encrypted. Do not use it on public Wi-Fi." to
            "与节点的连接未加密。请勿在公共 Wi-Fi 下使用。",
        "QR code is not available. Copy the address instead." to "无法生成二维码。请改用复制地址。",
        "The recovery phrase has a word that is not in the BIP39 word list." to
            "助记词中有不在 BIP39 词表中的单词。",

        // Error messages from the wallet, node and input checks.
        "The wallet could not be unlocked. The Android Keystore key may be invalid. Restore the wallet from an exported backup." to
            "无法解锁钱包。Android Keystore 密钥可能已失效。请用导出的备份恢复钱包。",
        "unknown wallet file version" to "钱包文件版本未知",
        "unknown signature scheme" to "签名方案未知",
        "the wallet has no addresses" to "钱包中没有地址",
        "a passphrase is required" to "需要口令",
        "this file is not a QSC wallet" to "该文件不是 QSC 钱包",
        "the wallet file has no addresses" to "钱包文件中没有地址",
        "this wallet needs its passphrase" to "此钱包需要口令",
        "the wallet has an invalid secret key" to "钱包中的私钥无效",
        "this wallet is missing its public key" to "钱包缺少公钥",
        "unsupported signature scheme" to "不支持的签名方案",
        "the secret key size does not match the signature scheme" to "私钥长度与签名方案不匹配",
        "the wallet has an invalid address" to "钱包中的地址无效",
        "the address does not match the public key" to "地址与公钥不匹配",
        "invalid wallet address" to "钱包地址无效",
        "invalid public key size" to "公钥长度无效",
        "invalid secret key size" to "私钥长度无效",
        "address and key do not match" to "地址与密钥不匹配",
        "the encrypted payload is not valid base64" to "加密数据不是有效的 base64",
        "the encrypted payload is truncated" to "加密数据不完整",
        "wrong passphrase or corrupted wallet" to "口令错误或钱包已损坏",
        "address must be 64 bytes" to "地址必须为 64 字节",
        "an address starts with Q" to "地址以 Q 开头",
        "an address is 129 characters" to "地址长度为 129 个字符",
        "the address is not hexadecimal" to "地址不是十六进制",
        "an address is 64 bytes" to "地址长度为 64 字节",
        "the address checksum is wrong" to "地址校验错误",
        "enter a node address" to "请输入节点地址",
        "the IPv6 address is not closed" to "IPv6 地址缺少右括号",
        "enter a node host" to "请输入节点主机",
        "the node port must be between 1 and 65535" to "节点端口必须在 1 到 65535 之间",
        "the prepared transaction has no transfer body" to "节点返回的交易没有转账内容",
        "address and amount counts differ" to "地址和金额数量不一致",
        "the chain id is empty" to "链 ID 为空",
        "there is no wallet to export" to "没有可导出的钱包",
        "enter an amount greater than zero" to "请输入大于零的金额",
        "the fee cannot be negative" to "手续费不能为负数",
        "there is no wallet" to "没有钱包",
        "the recipient is the sending address" to "收款地址是本钱包地址",
        "the balance does not cover the amount and fee" to "余额不足以支付金额和手续费",
        "the node rejected the transaction" to "节点拒绝了该交易",
        "cannot reach the node at %s. Check the address in Settings and that the node is online." to
            "无法连接到节点 %s。请检查设置中的地址，并确认节点在线。",
        "the node did not answer in time" to "节点未在规定时间内响应",
        "the node refused this request" to "节点拒绝了此请求",
        "the node call failed" to "节点调用失败",
        // App lock / security fixes. Long warning paragraphs fall back to
        // English until translated; short labels are translated here.
        "Wallet locked" to "钱包已锁定",
        "Unlock" to "解锁",
        "Unlock QSC Wallet" to "解锁 QSC 钱包",
        "Unlock with your device credential to open the wallet." to "使用设备凭据解锁钱包。",
        "Confirm to sign and send" to "确认签名并发送",
        "Authenticate, sign & send" to "验证、签名并发送",
        "Authentication was cancelled or failed." to "验证已取消或失败。",
        "No device lock is set" to "未设置设备锁",
        "I understand, continue" to "我明白，继续",
        "I understand, import anyway" to "我明白，仍然导入",
        "I understand, send anyway" to "我明白，仍然发送",
        "I checked my history" to "我已检查记录",
        "Transaction outcome unknown" to "交易结果未知",
        "Transaction confirmed" to "交易已确认",
        "Node reported: submitted (not yet confirmed)" to "节点报告：已提交（尚未确认）",
        "Fee cap (maximum)" to "手续费上限（最高）",
        "Maximum fee cap (QSC)" to "最高手续费上限 (QSC)",
        "Maximum total" to "最高总计",
        "Fee paid" to "已付手续费",
        "To (full address)" to "收款地址（完整）",
        "From (full address)" to "付款地址（完整）",
        "Recipient (full address)" to "收款地址（完整）",
        "Passphrase (12+ characters)" to "口令（至少 12 个字符）",
        "Use at least 12 characters." to "至少使用 12 个字符。",
        "Plaintext node connection" to "明文节点连接",
        "Connect anyway" to "仍然连接",
        "Current endpoint: %s" to "当前节点：%s",
        "Use a plaintext node endpoint?" to "使用明文节点？",
        "Save plaintext endpoint anyway" to "仍然保存明文节点",
        "Activity could not be loaded." to "无法加载活动记录。",
        "Import this wallet file anyway?" to "仍然导入此钱包文件？",
        "Unlock to erase this wallet" to "解锁以删除此钱包",
        "Unlock to export the encrypted backup" to "解锁以导出加密备份",
        "Unlock to change the node endpoint" to "解锁以更改节点地址",

        // 1.0.16: verified signing, lock, plaintext warnings, import warnings.
        "A previous transaction outcome is unknown. Check your history before sending again." to
            "上一笔交易的结果未知。再次发送前请先检查记录。",
        "Balance could not be loaded — refresh before sending." to
            "无法加载余额 — 发送前请刷新。",
        "Balance could not be loaded. This does not mean the balance is zero. Check the node connection and refresh." to
            "无法加载余额。这不代表余额为零。请检查节点连接并刷新。",
        "Balance may be out of date: the last refresh failed. Pull Refresh to retry." to
            "余额可能已过期：上次刷新失败。请点击刷新重试。",
        "Could not read the wallet file." to "无法读取钱包文件。",
        "Encrypted QSCW2 wallet file." to "加密的 QSCW2 钱包文件。",
        "Encrypted QSCW4 (scrypt) wallet file." to "加密的 QSCW4 (scrypt) 钱包文件。",
        "Enter a valid fee cap, or refresh so the network minimum fee is known." to
            "请输入有效的手续费上限，或先刷新以获取网络最低手续费。",
        "If the node asks for a fee above the cap, or a different recipient or amount, the transaction must be refused, not signed. This action cannot be undone." to
            "如果节点要求超过上限的手续费，或不同的收款地址或金额，交易必须被拒绝，不能签名。此操作无法撤销。",
        "Leave empty to pay the network minimum, up to the fee cap below. Zero does not mean a zero fee." to
            "留空则按网络最低手续费支付，且不超过下方的手续费上限。零不代表免手续费。",
        "Pasted from the clipboard. Clipboard contents can be swapped by other apps: verify the full recipient address in the review step before signing." to
            "已从剪贴板粘贴。剪贴板内容可能被其他应用替换：签名前请在确认步骤核对完整的收款地址。",
        "Plaintext endpoint: this connection is not encrypted and the node is not authenticated. Anyone on the network path (public Wi-Fi, ISP, router) can see your address and transactions and impersonate the node. Prefer grpcs://your-node-hostname:19009 with a valid TLS certificate." to
            "明文节点：此连接未加密，节点也未经认证。网络路径上的任何人（公共 Wi-Fi、运营商、路由器）都能看到你的地址和交易，并可冒充节点。建议使用带有效 TLS 证书的 grpcs://你的节点域名:19009。",
        "Refresh and check your history for this payment. Only send again if it is clearly absent." to
            "请刷新并检查记录中是否有这笔付款。只有确认完全没有这笔付款时才能再次发送。",
        "Some activity could not be loaded, so this history may be incomplete." to
            "部分活动记录无法加载，因此此记录可能不完整。",
        "TLS endpoint (grpcs://). The node must present a valid certificate for this hostname; there is no plaintext fallback. https:// is not accepted for the node endpoint." to
            "TLS 节点（grpcs://）。节点必须提供此域名的有效证书；不会回退到明文连接。节点地址不接受 https://。",
        "That file is too large to be a QSC wallet file." to "该文件过大，不可能是 QSC 钱包文件。",
        "The amount and fee cap do not fit the known balance." to
            "金额与手续费上限超出已知余额。",
        "The balance could not be loaded. Refresh before sending." to
            "无法加载余额。发送前请刷新。",
        "The balance could not be loaded. Refresh before sending; an unknown balance is not zero." to
            "无法加载余额。发送前请刷新；未知余额不等于零。",
        "The balance does not cover the amount and fee cap." to
            "余额不足以支付金额和手续费上限。",
        "The estimated network minimum fee is above your fee cap. Raise the cap to continue." to
            "预估网络最低手续费高于你的手续费上限。请提高上限后继续。",
        "The fee cap is below the estimated network minimum fee. Raise the cap or the fee." to
            "手续费上限低于预估网络最低手续费。请提高上限或手续费。",
        "The fee must never exceed your cap." to "手续费绝不能超过你的上限。",
        "The file is a QSC wallet.json encrypted under this passphrase. Anyone with the file can try passphrases offline, so use a long, unique passphrase of at least 12 characters and store the file offline." to
            "该文件是用此口令加密的 QSC wallet.json。任何人都可以离线用此文件尝试口令，因此请使用至少 12 个字符的长且唯一的口令，并将文件离线保存。",
        "The locally computed transaction hash was observed in your history." to
            "本机计算的交易哈希已出现在你的记录中。",
        "The node did not return all activity. Empty here does not mean there is no activity." to
            "节点未返回全部活动记录。这里为空不代表没有活动。",
        "The node reported the transaction as submitted. It is not confirmed until it appears in your history." to
            "节点报告交易已提交。在交易出现在你的记录中之前，它尚未确认。",
        "The node says it accepted the transaction. That is the node's claim, not proof: the payment is confirmed only when it appears in your history with confirmations. Do not resend while you wait." to
            "节点称已接受该交易。这只是节点的说法，不是证明：只有当交易出现在你的记录中并有确认数时才算确认。等待期间不要重复发送。",
        "The recipient is the sending address." to "收款地址就是付款地址。",
        "The send did not finish cleanly, so the transaction may already be on chain. Do NOT send again yet: a second send could pay twice." to
            "发送未正常完成，交易可能已经在链上。请先不要再次发送：重复发送可能导致重复付款。",
        "The wallet is locked. Unlock it first." to "钱包已锁定。请先解锁。",
        "This address has no QIP-55 checksum casing (all one case), so a typo would not be caught. Prefer the checksummed mixed-case form." to
            "此地址没有 QIP-55 校验大小写（全部同一大小写），拼写错误不会被发现。请优先使用带校验的混合大小写形式。",
        "This device has no PIN, pattern, password or biometric lock, so sending cannot be authenticated. Anyone holding this phone can send your funds. Set a device lock in Android Settings." to
            "此设备没有 PIN、图案、密码或生物识别锁，因此发送无法验证身份。任何拿到此手机的人都能转走你的资金。请在 Android 设置中设置设备锁。",
        "This device has no PIN, pattern, password or biometric lock, so this action cannot be authenticated. Anyone holding this phone can do it. Set a device lock in Android Settings." to
            "此设备没有 PIN、图案、密码或生物识别锁，因此此操作无法验证身份。任何拿到此手机的人都能执行。请在 Android 设置中设置设备锁。",
        "This device has no PIN, pattern, password or biometric lock, so this cannot be authenticated. Anyone holding this phone can open or erase the wallet. Set a device lock in Android Settings." to
            "此设备没有 PIN、图案、密码或生物识别锁，因此无法验证身份。任何拿到此手机的人都能打开或删除钱包。请在 Android 设置中设置设备锁。",
        "This wallet file is not in the expected encrypted format." to
            "此钱包文件不是预期的加密格式。",
        "Transaction confirmed in your history." to "交易已在你的记录中确认。",
        "Warning: this is an IP address. TLS certificates are normally issued for a hostname, so verification will likely fail. Use the node's DNS name with grpcs://." to
            "警告：这是一个 IP 地址。TLS 证书通常颁发给域名，因此验证很可能失败。请使用节点的 DNS 域名配合 grpcs://。",
        "Warning: this recipient address has no checksum casing." to
            "警告：此收款地址没有校验大小写。",
        "Endpoint %s is not encrypted (no grpcs:// TLS). Anyone on the network path can impersonate this node, see your address and transactions, and feed the app false balances and history. Use grpcs://your-node-hostname:19009 with a valid TLS certificate instead." to
            "节点 %s 未加密（没有 grpcs:// TLS）。网络路径上的任何人都能冒充此节点、查看你的地址和交易，并向应用提供虚假的余额和记录。请改用带有效 TLS 证书的 grpcs://你的节点域名:19009。",
        "This device has no PIN, pattern, password or biometric lock, so the wallet cannot verify it is you. Anyone holding this phone can open the wallet and send funds. Set a device lock in Android Settings. Showing the recovery phrase and exporting a backup stay disabled until you do." to
            "此设备没有 PIN、图案、密码或生物识别锁，因此钱包无法验证是你本人。任何拿到此手机的人都能打开钱包并转出资金。请在 Android 设置中设置设备锁。设置之前，显示助记词和导出备份将保持禁用。",
        "This device has no PIN, pattern, password or biometric lock, so this is disabled. Set a device lock in Android Settings first." to
            "此设备没有 PIN、图案、密码或生物识别锁，因此此功能已禁用。请先在 Android 设置中设置设备锁。",
        "This wallet is talking to %s without encryption. Anyone on the network path can see your address and transactions and can impersonate the node. Use a grpcs:// endpoint with a valid TLS certificate (see Settings)." to
            "此钱包正在以未加密方式连接 %s。网络路径上的任何人都能看到你的地址和交易，并可冒充节点。请使用带有效 TLS 证书的 grpcs:// 节点（见设置）。",
        "Warning: this wallet file appears to be UNENCRYPTED. Anyone who has this file can spend the funds, and the secret key may already have been copied. Import only if you trust where the file came from, then export an encrypted backup and delete plaintext copies." to
            "警告：此钱包文件看起来未加密。任何拥有此文件的人都能花掉资金，私钥也可能已被复制。只有信任文件来源时才导入；导入后请导出加密备份并删除明文副本。",
        "Warning: this wallet file uses a legacy or unknown encryption format. The legacy format has no integrity protection and a weak key derivation, so a wrong passphrase or a tampered file may not be detected. After importing, export a fresh encrypted backup." to
            "警告：此钱包文件使用旧版或未知的加密格式。旧版格式没有完整性保护，密钥派生也较弱，因此可能无法发现错误口令或被篡改的文件。导入后请导出新的加密备份。",
        "Warning: this wallet file uses the unsupported QSCW3 format. It must not be decrypted as a legacy file; importing will likely fail. Convert it with the node or web wallet first." to
            "警告：此钱包文件使用不受支持的 QSCW3 格式。它不能被当作旧版文件解密；导入很可能失败。请先用节点或网页钱包转换。",
        "Warning: this file is not recognised as an encrypted QSCW2/QSCW4 wallet. It may be plaintext, legacy-encrypted, or not a wallet at all. Import only if you trust its source." to
            "警告：此文件不是已识别的加密 QSCW2/QSCW4 钱包。它可能是明文、旧版加密文件，或根本不是钱包。只有信任来源时才导入。",
        "Estimated network minimum: %s QSC. The fee must never exceed your cap; if the node demands more, the send must stop and ask again." to
            "预估网络最低手续费：%s QSC。手续费绝不能超过你的上限；如果节点要求更多，发送将停止并再次询问。",
        "Network minimum (estimated %s QSC)" to "网络最低（预估 %s QSC）",
        "Network minimum fee is unknown (refresh first) or enter a cap yourself." to
            "网络最低手续费未知（请先刷新）或自行输入上限。",
        "Warning: the node connection (%s) is not encrypted. A network attacker can impersonate the node; only the local checks in this app stand between that node and your signature." to
            "警告：节点连接（%s）未加密。网络攻击者可以冒充节点；只有本应用的本地检查保护你的签名不被该节点利用。",
    ),
)

/** Table for one language choice. SYSTEM follows the phone language. */
fun textsFor(language: AppLanguage): Texts {
    val resolved = if (language == AppLanguage.SYSTEM) AppLanguage.systemLanguage() else language
    return if (resolved == AppLanguage.CHINESE) ChineseTexts else EnglishTexts
}

val LocalTexts = staticCompositionLocalOf { EnglishTexts }

/** Translate one UI text. The key is the English text. */
@Composable
@ReadOnlyComposable
fun str(key: String, vararg args: Any?): String = LocalTexts.current.get(key, *args)
