package com.salman.rcxggbot.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

// ---------------------------------------------------------------------------
// বাংলা গাইড (v2 feature 34). The ONE screen whose UI text is Bangla
// (Bengali script) by design — Salman's own step-by-step manual inside the
// app: DNS setup, battery settings, running the bot, glory target,
// pause/stop, and what to do when something goes wrong.
// ---------------------------------------------------------------------------

@Composable
private fun GuideSection(number: String, title: String, accent: Color, body: String) {
    NeonCard(accent = accent) {
        Column {
            SectionTitle("ধাপ $number", accent)
            Spacer(Modifier.height(8.dp))
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                color = RcxText,
                fontWeight = FontWeight.ExtraBold
            )
            Spacer(Modifier.height(6.dp))
            Text(body, style = MaterialTheme.typography.bodyMedium, color = RcxText)
        }
    }
}

@Composable
fun GuideScreen(onBack: () -> Unit) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(RcxSpacing.page),
        verticalArrangement = Arrangement.spacedBy(RcxSpacing.cardGap)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            GhostButton(
                text = "ফিরে যান",
                icon = Icons.AutoMirrored.Filled.ArrowBack,
                accent = RcxMuted,
                modifier = Modifier.width(118.dp),
                onClick = onBack
            )
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    "বাংলা গাইড",
                    style = MaterialTheme.typography.titleLarge,
                    color = RcxText,
                    fontWeight = FontWeight.Black
                )
                Text("ধাপে ধাপে পুরো সেটআপ ও ব্যবহার", style = MaterialTheme.typography.bodySmall)
            }
        }

        GuideSection(
            "১", "Private DNS বসানো", RcxCyan,
            "বট চালানোর আগে ফোনে একটা Private DNS বসাতে হয়, না হলে গেমের সার্ভারের সাথে কানেকশন আটকে যেতে পারে।\n\n" +
                "১. Settings ট্যাবে যান → Private DNS কার্ডে দুটো ঠিকানা দেখবেন: dns.google.com আর one.one.one.one — যেকোনো একটায় COPY চাপ দিন।\n" +
                "২. ওই কার্ডের OPEN PRIVATE DNS SETTINGS বোতামে চাপ দিলে ফোনের সেটিংস খুলবে।\n" +
                "৩. Settings → Network & internet → Private DNS → Private DNS provider hostname — ওখানে COPY করা ঠিকানাটা বসিয়ে Save করুন।\n" +
                "৪. ফিরে এসে কার্ডে ওই ঠিকানার সারিতে চাপ দিয়ে নিজের পছন্দ হিসেবে চিহ্নিত করে রাখুন।"
        )

        GuideSection(
            "২", "ব্যাটারি সেটিং ঠিক করা", RcxAmber,
            "বট ঘণ্টার পর ঘণ্টা চলে। ব্যাটারি সেভার চালু থাকলে Android স্ক্রিন বন্ধ হলেই বট মেরে ফেলবে।\n\n" +
                "১. অ্যাপ প্রথমবার খুললে যে অনুমতির বার্তা আসবে, সেখানে ALLOW চাপ দিন।\n" +
                "২. মিস হয়ে গেলে Settings ট্যাব → Phone Setup Wizard খুলুন — ধাপে ধাপে ব্যাটারি ছাড়, Autostart আর Background data ঠিক করে দেবে।\n" +
                "৩. Xiaomi/Oppo/Vivo ফোনে Autostart আলাদা করে ON করতে হয় — Wizard-এর ২ নম্বর ধাপে নিজের ফোনের ব্র্যান্ড অনুযায়ী পথ দেখানো আছে।"
        )

        GuideSection(
            "৩", "বট চালানো", RcxEmerald,
            "Home ট্যাব থেকে তিনভাবে বট চালু করা যায়:\n\n" +
                "• 1 Squad — 4 Bots: নতুন ৪টা গেস্ট অ্যাকাউন্ট তৈরি হয়ে একটা স্কোয়াড হিসেবে খেলা শুরু করবে।\n" +
                "• 2 Squads — 8 Bots: নতুন ৮টা অ্যাকাউন্ট, দুটো স্কোয়াড।\n" +
                "• Load Saved Accounts: আগে তৈরি করা, ফোনে সেভ থাকা অ্যাকাউন্টগুলো আবার চালু হবে।\n\n" +
                "তারপর Server region (BD অথবা IND) বেছে নিন। গিল্ডে অটো-জয়েন চাইলে Guild ID লিখুন, না চাইলে ঘরটা খালি রাখুন। শেষে বড় START ENGINE বোতামে চাপ দিন। বট চলতে থাকলে উপরে LIVE লেখা আর notification-এ লাইভ হিসাব দেখাবে — অ্যাপ বন্ধ করে রাখলেও বট খেলতে থাকবে।"
        )

        GuideSection(
            "৪", "Glory টার্গেট", RcxMagenta,
            "Home ট্যাবে Glory target ঘরে একটা সংখ্যা লিখে দিলে (যেমন 500), মোট glory ওই সংখ্যায় পৌঁছালেই বট নিজে নিজে থেমে যাবে আর Target reached notification আসবে। ঘর খালি রাখলে কোনো টার্গেট থাকবে না — বট চলতেই থাকবে যতক্ষণ না আপনি থামান। চলার সময় Live ট্যাবে টার্গেটের দিকে কতটা এগিয়েছে তা progress bar-এ দেখা যাবে।"
        )

        GuideSection(
            "৫", "বট Pause / Stop করা", RcxCyan,
            "• একটা বট থামাতে: Bots ট্যাবে ওই অ্যাকাউন্টের কার্ডে Pause চাপ দিন। আবার চালু করতে Resume।\n" +
                "• সব বট একসাথে থামাতে: Bots ট্যাবের উপরে Pause all।\n" +
                "• পুরো ইঞ্জিন বন্ধ করতে: Home বা Live ট্যাবে STOP ENGINE, অথবা notification-এর Stop engine বোতাম।\n" +
                "• কোনো বট মুছে ফেলতে: Bots ট্যাবে Delete — তবে মনে রাখবেন, মুছে ফেলা অ্যাকাউন্ট সেভ তালিকা থেকেও চলে যাবে।"
        )

        GuideSection(
            "৬", "সমস্যা হলে কী করবেন", RcxRed,
            "• বট চালু হচ্ছে না / মাঝপথে থেমে যাচ্ছে: Home ট্যাবে HEALTH CHECK-এর RUN CHECK চাপ দিন। কোন জায়গায় সমস্যা লাল দাগে দেখাবে, পাশে ঠিক করার বোতামও থাকবে।\n" +
                "• ফোন বট মেরে ফেলছে: Setup Wizard-এর ৪টা ধাপ আবার মিলিয়ে দেখুন — বিশেষ করে ব্যাটারি ছাড় আর Autostart।\n" +
                "• ইন্টারনেট চলে গেলে: চিন্তা নেই — নেট ফিরলেই বট নিজে আবার চালু হয়ে যাবে (Auto-resume)।\n" +
                "• ব্যাটারি কমে গেলে: Settings-এ Battery guard চালু থাকলে বট নিজে pause হবে, চার্জে দিলে আবার চলবে।\n" +
                "• কোনো অ্যাকাউন্ট ব্যান হলে: লাল Alert notification আসবে, আর সিস্টেম নিজে নতুন অ্যাকাউন্ট এনে স্কোয়াড ঠিক করে নেবে।\n" +
                "• তারপরও সমস্যা থাকলে Live ট্যাবের log পড়ুন — ওখানেই প্রতিটা ঘটনা লাইনে লাইনে লেখা থাকে।"
        )

        Text(
            "টিপস: মাঝে মাঝে বিরতি দিয়ে চালালে (Settings → Break mode) বটের চলার ধরনটা স্বাভাবিক থাকে। Safe প্রিসেট বেছে নিলে বিরতি আর Battery guard দুটোই একসাথে চালু হয়ে যায়।",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}
