package com.aulara.notification.dispatch;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The email a school owner gets when the platform decides on their signup: an approval with a sign-in link, or a
 * rejection with the reason. French content, every interpolated value HTML-escaped.
 */
class EmailTemplateRendererSignupDecisionTest {

    private final EmailTemplateRenderer renderer = new EmailTemplateRenderer("fr");

    @Test
    void anApprovalCarriesTheSchoolAndASignInLink() {
        EmailMessage mail = renderer.forSignupDecision("owner@school.test", "Lycee Les Cedres", true, null,
                "https://app.aulara.app/login?school=lycee-les-cedres");

        assertThat(mail.to()).isEqualTo("owner@school.test");
        assertThat(mail.subject()).contains("approuvé");
        assertThat(mail.html()).contains("Lycee Les Cedres").contains("https://app.aulara.app/login?school=lycee-les-cedres")
                .contains("Me connecter");
    }

    @Test
    void aRejectionStatesTheReasonAndHasNoLink() {
        EmailMessage mail = renderer.forSignupDecision("owner@school.test", "Shady School", false,
                "Not a real school", null);

        assertThat(mail.subject()).contains("pas été retenue");
        assertThat(mail.html()).contains("Shady School").contains("Motif").contains("Not a real school");
        assertThat(mail.html()).doesNotContain("href=");
    }

    @Test
    void theReasonAndTheSchoolNameAreHtmlEscaped() {
        EmailMessage mail = renderer.forSignupDecision("owner@school.test", "<b>Evil</b> & Co", false,
                "<script>alert(1)</script>", null);

        assertThat(mail.html()).doesNotContain("<script>").doesNotContain("<b>Evil</b>");
        assertThat(mail.html()).contains("&lt;script&gt;").contains("&lt;b&gt;Evil&lt;/b&gt; &amp; Co");
    }

    @Test
    void englishLocaleRendersEnglishContentLeftToRight() {
        EmailTemplateRenderer en = new EmailTemplateRenderer("en");
        EmailMessage mail = en.forSignupDecision("owner@school.test", "Green Valley", true, null,
                "https://app.aulara.app/login");

        assertThat(mail.subject()).contains("approved");
        assertThat(mail.html()).contains("Green Valley").contains("Sign in").contains("dir=\"ltr\"");
    }

    @Test
    void arabicLocaleRendersArabicContentRightToLeft() {
        EmailTemplateRenderer ar = new EmailTemplateRenderer("ar");
        EmailMessage mail = ar.forSignupDecision("owner@school.test", "مؤسسة", true, null,
                "https://app.aulara.app/login");

        assertThat(mail.subject()).contains("الموافقة");
        assertThat(mail.html()).contains("dir=\"rtl\"").contains("تسجيل الدخول");
    }
}
