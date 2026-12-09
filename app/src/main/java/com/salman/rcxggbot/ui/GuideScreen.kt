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
                    style = MaterialTheme.typography.headlineSmall,
                    color = RcxText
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
            "৩", "বট চালানো — ধাপে ধাপে", RcxEmerald,
            "Home ট্যাবে এখন সবকিছু তিন ধাপে সাজানো:\n\n" +
                "• ধাপ ১ — আপনার বট: বট না থাকলে CREATE 4 BOTS বা CREATE 8 BOTS চাপ দিন। একবার তৈরি করা বট ফোনে থেকে যায় — প্রতিবার নতুন বানাতে হয় না, ব্যান না হলে একই বট বারবার ব্যবহার হয়। চাইলে Bot name ঘরে নিজের পছন্দের নামও দিতে পারেন।\n" +
                "• ধাপ ২ — আপনার গিল্ড: Guild ID লিখে ADD GUILD & SEND REQUEST চাপ দিন। ফ্রি থাকা ৪টা বট ওই গিল্ডে জয়েনের রিকোয়েস্ট পাঠাবে। আরেকটা গিল্ডে চালাতে চাইলে আবার ID দিয়ে আরেকটা গিল্ড যোগ করুন — বটগুলো ভাগ হয়ে যাবে, প্রতিটা গিল্ডে ৪টা করে। প্রতিটা কার্ডে গিল্ডের আসল নাম আর level দেখা যাবে।\n" +
                "• ধাপ ৩ — অটোমেটিক: গিল্ড রিকোয়েস্ট accept করলেই বটগুলো নিজে নিজে স্কোয়াড বানিয়ে ম্যাচ খেলা শুরু করবে — আলাদা করে কিছু চাপতে হবে না।\n\n" +
                "কোনো গিল্ড থামাতে ওই গিল্ডের কার্ডে STOP THIS GUILD চাপ দিন — বটগুলো গিল্ড ছেড়ে ফ্রি হয়ে যাবে, পরে অন্য গিল্ডে আবার ব্যবহার করা যাবে, নতুন অ্যাকাউন্ট লাগবে না। সব একসাথে থামাতে STOP ALL GUILDS।\n\n" +
                "আগের Classic পদ্ধতিটাও (একসাথে নতুন ৪/৮টা বট বানিয়ে চালানো, বা সেভ করা অ্যাকাউন্ট load করা) Home-এর নিচে CLASSIC START & ADVANCED OPTIONS-এর ভেতরে আগের মতোই আছে।"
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
                "• কোনো অ্যাকাউন্ট ব্যান হলে: লাল Alert notification আসবে। ব্যান হওয়া বট banned হিসেবে চিহ্নিত হয়ে থাকবে — ওটা আর কখনো ব্যবহার হবে না। পুলে বট কমে গেলে ধাপ ১ থেকে নতুন বট বানিয়ে নিন।\n" +
                "• তারপরও সমস্যা থাকলে Live ট্যাবের log পড়ুন — ওখানেই প্রতিটা ঘটনা লাইনে লাইনে লেখা থাকে।"
        )

        Text(
            "টিপস: মাঝে মাঝে বিরতি দিয়ে চালালে (Settings → Break mode) বটের চলার ধরনটা স্বাভাবিক থাকে। Safe প্রিসেট বেছে নিলে বিরতি আর Battery guard দুটোই একসাথে চালু হয়ে যায়।",
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(horizontal = 4.dp)
        )
    }
}
