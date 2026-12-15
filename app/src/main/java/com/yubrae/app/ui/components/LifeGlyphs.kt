package com.yubrae.app.ui.components

internal fun LedgerGlyphs.life() {
    // 医疗健康
    glyph("medical_services") {
        line("M8 7V5Q8 3 10 3H14Q16 3 16 5V7")
        solid("M5 7H19Q22 7 22 10V18Q22 21 19 21H5Q2 21 2 18V10Q2 7 5 7Z")
        white("M10.5 9.5H13.5V12.5H16.5V15.5H13.5V18.5H10.5V15.5H7.5V12.5H10.5Z")
        line("M5 7V10M19 7V10")
    }
    glyph("local_hospital") {
        line("M5 3H2.5V8C2.5 15 13.5 15 13.5 8V3H11M8 13V16C8 23 18.5 23 18.5 16V13")
        solid("M18.5 6Q22 6 22 9.5Q22 13 18.5 13Q15 13 15 9.5Q15 6 18.5 6Z")
        shine("M18.5 9.4V9.6")
        fill("M2 7H4C4 13 12 13 12 7H14C14 16 2 16 2 7Z")
    }
    glyph("medication") {
        shape("M4 12L12 4C17 -1 25 7 20 12L12 20C7 25 -1 17 4 12Z")
        solid("M4 12L8 8L16 16L12 20C7 25 -1 17 4 12Z")
        shine("M5.5 16.5Q5 15 7 13")
    }
    glyph("monitor_heart") {
        solid("M12 21C9 19 2 14 2 9C2 3 9 2 12 6C15 2 22 3 22 9C22 14 15 19 12 21Z")
        shine("M5.5 11.5H9L11 8L13.5 15L15.5 11.5H18.5")
    }
    glyph("health_and_safety") {
        shape("M12 2Q16 5 21 5V10C21 16 16 20 12 22C8 20 3 16 3 10V5Q8 5 12 2Z")
        fill("M10 6.5H14V10H17.5V14H14V17.5H10V14H6.5V10H10Z")
    }

    // 差旅住宿
    glyph("explore") {
        shape("M12 2C25.3 2 25.3 22 12 22C-1.3 22 -1.3 2 12 2Z")
        line("M12 2V4M12 20V22M2 12H4M20 12H22")
        solid("M18 6L15 15L6 18L9 9Z")
        accent("M14 14.5L7.5 16.5L9.7 10Z")
        line("M9 9L15 15")
    }
    glyph("flight") {
        solid("M13 8L18 3Q22 1 21 6L16 11L17 19L14 21L11 14L7 17V20L5 21L4 17L2 15L4 13L7 14L10 10L3 7L5 5Z")
        shine("M15 8.5L18.5 5")
        accent("M5 6H9L9.5 8Z")
    }
    glyph("hotel") {
        shape("M2 5H5V9H8Q11 9 11 13H22V18H2Z")
        solid("M11 8H17Q22 8 22 13V15H11Z")
        line("M2 17V20M22 17V20M5 13H11")
    }
    glyph("confirmation_number") {
        solid("M4 5H20Q22 5 22 7V9C18 9 18 15 22 15V17Q22 19 20 19H4Q2 19 2 17V15C6 15 6 9 2 9V7Q2 5 4 5Z")
        line("M16.5 5V7M16.5 11V13M16.5 17V19")
        white("M5.5 15.5L9 10L11 13L12.5 11L15 15.5Z")
        accent("M12.5 7C14.5 7 14.5 10 12.5 10C10.5 10 10.5 7 12.5 7Z")
    }
    glyph("backpack") {
        shape("M7 17C0 12 4 2 12 2C20 2 24 12 17 17Z")
        accent("M8 6C11 6 11 10 8 10C5 10 5 6 8 6Z")
        fill("M5 14L9 11L11 13L15 7L19 13L16 17H8Z")
        white("M12 11.5L15 7L17 10L15 9.5L14 11Z")
        solid("M7 16H17L20 21H4Z")
        shine("M10 18.5H14")
    }

    // 学习成长
    glyph("school") {
        shape("M6 10V17Q12 22 18 17V10Z")
        solid("M2 8L12 3L22 8L12 13Z")
        line("M12 8L21 11V16")
        accent("M21 14L22.5 19H19.5Z")
    }
    glyph("book") {
        solid("M2 6Q7 4 12 7Q17 4 22 6V21Q17 19 12 21Q7 19 2 21Z")
        shape("M3.5 4Q8 3 12 6Q16 3 20.5 4V17Q16 16 12 19Q8 16 3.5 17Z")
        line("M12 6V19")
        fill("M6 4.5L9.5 5.2V13L7.7 11L6 13Z")
    }
    glyph("menu_course") {
        line("M12 3V5M10 15L6 21M14 15L18 21M8 19H16")
        solid("M4 5H20Q22 5 22 7V13Q22 15 20 15H4Q2 15 2 13V7Q2 5 4 5Z")
        shine("M5.5 8.5H13M5.5 11.5H10")
        accent("M14 12H19V14H14Z")
    }
    glyph("edit_note") {
        shape("M17 7V19Q17 21 15 21H5Q3 21 3 19V5Q3 3 5 3H13Z")
        line("M12 3V8H17M6 11H10M6 15H8")
        solid("M11 16L19 8L22 11L14 19L10 20Z")
        accent("M11 18.8L11.5 16.7L13.2 18.3Z")
        line("M17 10L20 13")
    }
    glyph("stationery") {
        shape("M5 13L3 5L9 3L12 12ZM13 12L16 4L19 2L21 6L18 13Z")
        line("M4 8L6 7.5M16 5L20 6")
        solid("M4 11H20L18.5 19Q18 22 15 22H9Q6 22 5.5 19Z")
        shine("M8 14L8.7 18")
        accent("M12 14H16V17H12Z")
    }

    // 人情社交
    glyph("groups") {
        shape("M15.5 5C20.8 5 20.8 13 15.5 13C10.2 13 10.2 5 15.5 5Z")
        shape("M9 19C9 11 22 11 22 19Q22 20 21 20H10Z")
        solid("M9 3C15 3 15 12 9 12C3 12 3 3 9 3Z")
        solid("M2 19C2 10 16 10 16 19Q16 21 14 21H4Q2 21 2 19Z")
        shine("M6 17Q7 15.5 9 15.5")
    }
    glyph("card_giftcard") {
        solid("M7 3H17Q20 3 20 6V19Q20 22 17 22H7Q4 22 4 19V6Q4 3 7 3Z")
        line("M4 7Q12 14 20 7")
        accent("M12 7C17 7 17 14.5 12 14.5C7 14.5 7 7 12 7Z")
        shine("M9 18H15")
    }
    glyph("redeem") {
        shape("M12 8C1 8 4 -4 12 8C20 -4 23 8 12 8Z")
        solid("M4 11H20V19Q20 21 18 21H6Q4 21 4 19Z")
        shape("M3.5 8H20.5Q22 8 22 9.5V12H2V9.5Q2 8 3.5 8Z")
        accent("M10 8.8H14V20.2H10Z")
        line("M10 8V21M14 8V21")
    }
    glyph("elderly") {
        solid("M3 12C3 4 7 3 12 3C17 3 21 4 21 12V16H3Z")
        shape("M4 11Q10 10 12 6Q14 10 20 11V14C20 24 4 24 4 14Z")
        line("M6 13Q6 17 9 17Q11 17 11 13ZM13 13Q13 17 15.5 17Q18 17 18 13ZM11 14H13")
        ink("M10 18H14Q12 20 10 18Z")
    }
    glyph("favorite") {
        shape("M3 7C3 3 8 2 10 5C12 2 17 3 17 7C17 11 12 14 10 16C8 14 3 11 3 7Z")
        solid("M7 12C7 8 12 7 14.5 10C17 7 22 8 22 12C22 16 17 19 14.5 21C12 19 7 16 7 12Z")
        shine("M10 13Q10 11.5 11.5 11.5")
    }

    // 宠物生活
    glyph("pets") {
        solid("M5 18C5 15 9 10 12 10C15 10 19 15 19 18C19 23 14 20 12 20C10 20 5 23 5 18Z")
        ink("M3 8C5 7 8 13 5 14C2 15 0 9 3 8ZM21 8C19 7 16 13 19 14C22 15 24 9 21 8Z")
        ink("M8 2.5C11 2 12.5 8 9 9C6 10 5 3 8 2.5ZM16 2.5C13 2 11.5 8 15 9C18 10 19 3 16 2.5Z")
        shine("M9 16.5L10.5 14.5")
    }
    glyph("pet_food") {
        shape("M5 11Q4 7 8 7C9 3 15 3 16 7Q20 7 19 11Z")
        accent("M8 10Q8 6 11 8Q14 5 16 10Z")
        solid("M5 10H19L22 18Q22 20 20 20H4Q2 20 2 18Z")
        white("M9 14C7 11 5.5 15 7.5 15C5.5 16 7 19 9 16H15C17 19 18.5 16 16.5 15C18.5 15 17 11 15 14Z")
    }
    glyph("pet_supplies") {
        shape("M2 7C2 2 22 2 22 7V12H2Z")
        solid("M2 7C5 10 19 10 22 7V13C19 16 5 16 2 13Z")
        line("M12 13V16")
        shape("M8.5 18C8.5 14 15.5 14 15.5 18C15.5 22.5 8.5 22.5 8.5 18Z")
        accent("M10 18C10 16 14 16 14 18C14 20 10 20 10 18Z")
        shine("M5 11.5L6 11.8")
    }
    glyph("healing") {
        shape("M3 13L4 3L10 7Q12 6 14 7L20 3L21 13C21 24 3 24 3 13Z")
        ink("M6 10H8V13H6ZM16 10H18V13H16Z")
        fill("M10.7 11H13.3V13.5H16V16H13.3V18.5H10.7V16H8V13.5H10.7Z")
        accent("M5.5 6L8 7.5L5.5 9ZM18.5 6L16 7.5L18.5 9Z")
    }

    // 亲子育儿
    glyph("stroller") {
        line("M2 6H4L6 11M8 19L16 13M18 19L10 13")
        shape("M13 11V3C18 3 22 6 22 11Z")
        line("M13 11L19 5")
        solid("M5 11H22Q21 17 14 17H12Q6 17 5 11Z")
        ink("M8 17.5C11 17.5 11 22 8 22C5 22 5 17.5 8 17.5ZM18 17.5C21 17.5 21 22 18 22C15 22 15 17.5 18 17.5Z")
        shine("M9 13.5L12 14.5")
    }
    glyph("child_care") {
        shape("M10 8L13 5Q15 4 17 5C17 0 24 7 19 7Q20 9 19 11L16 14Z")
        shape("M10 7L17 14L10 21Q8 23 6 21L3 18Q1 16 3 14Z")
        fill("M4 15L6 13H16L9 20Q8 21 7 20L4 17Q3 16 4 15Z")
        solid("M9 7L11.5 4.5L19.5 12.5L17 15Z")
        line("M6 12L8 14M4 15L5 16")
    }
    glyph("toys") {
        solid("M5 10C0 8 3 1 7 4L9 6Q12 5 15 6L17 4C21 1 24 8 19 10C23 16 19 21 12 21C5 21 1 16 5 10Z")
        white("M12 12C19 12 19 19 12 19C5 19 5 12 12 12Z")
        ink("M7 10H9V12H7ZM15 10H17V12H15ZM10 14H14Q12 18 10 14Z")
        accent("M5 6Q6 5 7 7L6 8Q4 8 5 6ZM19 6Q18 5 17 7L18 8Q20 8 19 6Z")
    }
    glyph("early_edu") {
        shape("M2 13H12V21H2Z")
        solid("M12 13H22V21H12Z")
        solid("M7 11V8L12 3L17 8V11Z")
        accent("M5 17C5 14.3 9 14.3 9 17C9 19.7 5 19.7 5 17Z")
        white("M17 14.5L20 19H14Z")
    }

    // 金融保险
    glyph("assured_workload") {
        solid("M5 3H19Q22 3 22 6V17Q22 20 19 20H5Q2 20 2 17V6Q2 3 5 3Z")
        line("M5 20V22M19 20V22M18 8V15")
        shape("M10 6C17 6 17 17 10 17C3 17 3 6 10 6Z")
        line("M10 11.5V6M10 11.5L5.5 14M10 11.5L14.5 14")
        accent("M10 9C13 9 13 14 10 14C7 14 7 9 10 9Z")
    }
    glyph("currency_exchange") {
        shape("M3 3H17V20L14.5 18L11.5 20L8.5 18L6 20L3 18Z")
        line("M6 7H14M6 11H9")
        solid("M16 10C24 10 24 22 16 22C8 22 8 10 16 10Z")
        shine("M13.5 16H18.5")
    }
    glyph("verified_user") {
        shape("M5 2H15L20 7V20H5Q3 20 3 18V4Q3 2 5 2Z")
        line("M14 2V8H20M6 7H10M6 11H9M6 15H8")
        accent("M13 16H20L21 22L17 20L13 22Z")
        solid("M16.5 8C23.8 8 23.8 19 16.5 19C9.2 19 9.2 8 16.5 8Z")
        shine("M14 13.5L16 15.5L19 12")
    }
    glyph("percent") {
        shape("M12 2C25.3 2 25.3 22 12 22C-1.3 22 -1.3 2 12 2Z")
        solid("M8.5 6C11.8 6 11.8 11 8.5 11C5.2 11 5.2 6 8.5 6Z")
        solid("M15.5 13C18.8 13 18.8 18 15.5 18C12.2 18 12.2 13 15.5 13Z")
        line("M7 17L17 7")
    }
    glyph("trending_down") {
        fill("M3 10L7 14V21H3ZM10 15L14 12V21H10ZM17 16L21 20V21H17Z")
        line("M2 3L10 11L14 7L22 15M22 9V15H16")
        line("M2 21H22")
    }

    // 其他支出
    glyph("more_horiz") {
        shape("M3 10V7Q3 5 5 5L17 3Q19 3 19 5V11Z")
        solid("M3 7Q3 9 6 9H19Q22 9 22 12V18Q22 21 19 21H6Q3 21 3 18Z")
        white("M8 13.5C10 13.5 10 16.5 8 16.5C6 16.5 6 13.5 8 13.5ZM12.5 13.5C14.5 13.5 14.5 16.5 12.5 16.5C10.5 16.5 10.5 13.5 12.5 13.5ZM17 13.5C19 13.5 19 16.5 17 16.5C15 16.5 15 13.5 17 13.5Z")
    }
    glyph("volunteer_activism") {
        solid("M12 12C9 10 6 8 6 5C6 2 10 1 12 4C14 1 18 2 18 5C18 8 15 10 12 12Z")
        shape("M3 14H9L14 16L20 13Q23 13 21 16L14 21H3Z")
        line("M7 14V21M14 16L10 17")
        accent("M4 15H6V20H4Z")
    }
    glyph("priority_high") {
        solid("M10 4Q12 1 14 4L22 18Q23 21 20 21H4Q1 21 2 18Z")
        white("M10.5 8H13.5L13 14H11Z")
        white("M12 15.5C14 15.5 14 18.5 12 18.5C10 18.5 10 15.5 12 15.5Z")
    }
}
