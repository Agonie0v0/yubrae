package com.yubrae.app.ui.components

internal fun LedgerGlyphs.more() {
    // 运动与休闲
    glyph("sports_soccer") {
        shape("M12 2C25.3 2 25.3 22 12 22C-1.3 22 -1.3 2 12 2Z")
        fill("M8 3Q12 1 16 3L12 5ZM2 9L5 12L3 16ZM21 16L19 12L22 9ZM6 20L8 17L11 22ZM13 22L16 17L18 20Z")
        line("M12 4V8M4 12L8 11M20 12L16 11M8 18L10 15M16 18L14 15")
        ink("M12 7L17 11L15 16H9L7 11Z")
    }
    glyph("self_improvement") {
        solid("M12 2C15.7 2 15.7 7.5 12 7.5C8.3 7.5 8.3 2 12 2Z")
        line("M3 14Q6 14 8 11Q12 7 16 11Q18 14 21 14M12 10V15")
        solid("M12 17C2 12 1 21 9 21H15C23 21 22 12 12 17Z")
        line("M12 17L8 21")
    }
    glyph("beach_access") {
        line("M14 9L10 20M4 21Q10 19 18 21M16 5L17 2")
        solid("M4 9C8 0 23 5 21 15Z")
        shape("M9 10.8Q11 4 16 4.5Q18.5 8 16 13.2Z")
        accent("M4 3C6.5 3 6.5 7 4 7C1.5 7 1.5 3 4 3Z")
    }
    glyph("sports_basketball") {
        solid("M12 2C25.3 2 25.3 22 12 22C-1.3 22 -1.3 2 12 2Z")
        line("M3 8L21 16M8 21L16 3M7 4C12 10 9 15 3 16M17 20C12 14 15 9 21 8")
    }
    glyph("sports_tennis") {
        shape("M9 15C3 9 15 -2 20 4C26 10 15 21 9 15Z")
        fill("M11 13C7 9 15 2 18 6C22 10 14 17 11 13Z")
        solid("M3 18L8 13L11 16L6 21C4 23 1 20 3 18Z")
        line("M13 6L18 11M12 12L17 7")
        solid("M19 16C23 16 23 22 19 22C15 22 15 16 19 16Z")
    }
    glyph("pool") {
        solid("M17.5 7C21.5 7 21.5 13 17.5 13C13.5 13 13.5 7 17.5 7Z")
        solid("M4 15L10 10L7 7L3 9L2 7L8 3L16 11L13 16Z")
        shape("M2 14Q4.5 16 7 14Q9.5 16 12 14Q14.5 16 17 14Q19.5 16 22 14V19Q19.5 21 17 19Q14.5 21 12 19Q9.5 21 7 19Q4.5 21 2 19Z")
    }
    glyph("hiking") {
        shape("M12 2C15.5 2 15.5 7 12 7C8.5 7 8.5 2 12 2Z")
        solid("M8 7H12L10 15H6ZM5 6L7 7L5 13L3 12Z")
        line("M8 14L6 21M10 14L14 17V21M12 8L15 12H20M20 8L18 21")
    }
    glyph("park") {
        solid("M7 16C1 16 1 8 5 7C7 0 17 0 19 7C23 8 23 16 17 16Z")
        line("M12 10V21M12 14L8 10M12 14L16 10M5 21H19")
    }
    glyph("nightlife") {
        shape("M2 6H20L11 16Z")
        fill("M7 10H15L11 15Z")
        line("M11 16V21M6 21H16M8 9L5 3H3")
        solid("M17.5 2C22 2 22 9 17.5 9C13 9 13 2 17.5 2Z")
        accent("M19 12Q19 15 22 15Q19 15 19 18Q19 15 16 15Q19 15 19 12Z")
    }

    // 健康与医疗
    glyph("local_pharmacy") {
        shape("M3 9H21V21H3Z")
        solid("M5 3H19L22 9Q19.5 12 17 9Q14.5 12 12 9Q9.5 12 7 9Q4.5 12 2 9Z")
        fill("M10.5 12H13.5V14.5H16V17.5H13.5V20H10.5V17.5H8V14.5H10.5Z")
    }
    glyph("vaccines") {
        line("M3 3L8 8M2 5L5 2M4 11L11 4M16 16L22 22")
        shape("M5 10L10 5L19 14L14 19Z")
        fill("M10 14L14 10L18 14L14 18Z")
        line("M8 13L10 11M11 16L13 14")
    }
    glyph("bloodtype") {
        shape("M8 3H16V17C16 23 8 23 8 17Z")
        fill("M9 11Q12 13 15 11V17C15 21 9 21 9 17Z")
        line("M6 3H18M8 7H11")
        shine("M11 15V17")
    }
    glyph("psychology") {
        shape("M6 21V16C-1 7 8 -1 16 3Q20 5 20 10L22 14H19V18H15V21Z")
        fill("M11 13C4 9 7 4 11 7C15 4 18 9 11 13Z")
    }
    glyph("visibility") {
        shape("M2 12Q12 -3 22 12Q12 27 2 12Z")
        solid("M12 7C18.6 7 18.6 17 12 17C5.4 17 5.4 7 12 7Z")
        white("M11 9C13 9 13 12 11 12C9 12 9 9 11 9Z")
    }

    // 学习与办公
    glyph("menu_book") {
        solid("M7 3H19V21H7Q4 21 4 18V6Q4 3 7 3Z")
        shape("M7 16H19V21H7C4 21 4 16 7 16Z")
        shine("M8 7H15M8 11H12")
        accent("M13 16H17V22L15 20L13 22Z")
    }
    glyph("office_folder") {
        shape("M2 19V6Q2 4 4 4H9L12 7H18Q20 7 20 9V19Z")
        solid("M2 20L5 10H22L19 20Z")
        shine("M8 13.5H13")
    }
    glyph("palette") {
        shape("M12 2C-1 2 -1 21 12 22Q17 22 15 18Q12 14 18 14C26 14 21 2 12 2Z")
        solid("M7 7C10 7 10 11 7 11C4 11 4 7 7 7Z")
        fill("M12 4C15 4 15 8 12 8C9 8 9 4 12 4ZM17 7C20 7 20 11 17 11C14 11 14 7 17 7Z")
        accent("M8 13C12 13 12 19 8 19C4 19 4 13 8 13Z")
    }
    glyph("science") {
        shape("M9 3H15V10L21 19Q22 21 19 21H5Q2 21 3 19L9 10Z")
        fill("M8.5 13Q12 15 15.5 13L20 20H4Z")
        line("M7 3H17M12 7H15")
        shine("M9 17H9.2M14 16H14.2")
    }
    glyph("translate") {
        shape("M2 3H15V16H2Z")
        line("M5 7H12M8.5 5V7M6 9Q8 12 11 13M11 7Q10 11 6 13")
        solid("M12 9H22V21H10V11Q10 9 12 9Z")
        shine("M13 18L16 12L19 18M14 16.5H18")
    }

    // 钱包与分类
    glyph("account_balance_wallet") {
        shape("M6 10L8 3H19L17 14Z")
        solid("M5 7H18Q21 7 21 10V18Q21 21 18 21H5Q2 21 2 18V10Q2 7 5 7Z")
        shape("M16 11H22V17H16C12 17 12 11 16 11Z")
        line("M17 14H17.2")
        shine("M6 11V17")
    }
    glyph("credit_card") {
        solid("M5 5H19Q22 5 22 8V16Q22 19 19 19H5Q2 19 2 16V8Q2 5 5 5Z")
        ink("M2 8H22V11H2Z")
        shine("M5 15H10")
        accent("M15 13H19V16.5H15Z")
    }
    glyph("label") {
        solid("M4 5H16L22 12L16 19H4Q2 19 2 17V7Q2 5 4 5Z")
        shine("M6 10H13M6 14H10")
        white("M17 10.5C19 10.5 19 13.5 17 13.5C15 13.5 15 10.5 17 10.5Z")
    }
    glyph("category") {
        solid("M9 3H15V8H9ZM3 16H9V21H3ZM15 16H21V21H15Z")
        line("M12 8V12M6 16V12H18V16")
    }

    // 日期、提醒与状态
    glyph("today") {
        shape("M5 5H19Q21 5 21 7V19Q21 21 19 21H5Q3 21 3 19V7Q3 5 5 5Z")
        solid("M3 9V7Q3 5 5 5H19Q21 5 21 7V9Z")
        line("M8 3V6M16 3V6")
        fill("M12 19C3 13 9 10 12 13C15 10 21 13 12 19Z")
    }
    glyph("event_repeat") {
        line("M3 11C3 3 12 0 19 6L21 9M16 9H21V4M21 13C21 21 12 24 5 18L3 15M8 15H3V20")
        solid("M12 8C17 8 17 16 12 16C7 16 7 8 12 8Z")
    }
    glyph("flag") {
        solid("M5 5C10 0 14 8 21 3V14C14 19 10 11 5 16Z")
        shine("M8 7Q10 6 13 8")
        line("M5 3V22")
    }
    glyph("bookmark") {
        solid("M7 3H17Q19 3 19 5V22L12 17L5 22V5Q5 3 7 3Z")
        shine("M9 7H15M9 11H13")
    }
    glyph("push_pin") {
        line("M10 14L3 21")
        solid("M5 10Q8 9 11 6L10 4L12 2L22 12L20 14L18 13Q15 16 14 19Z")
        line("M11 6L18 13")
        shine("M10 11L13 14")
    }
    glyph("check_circle") {
        solid("M12 2C25.3 2 25.3 22 12 22C-1.3 22 -1.3 2 12 2Z")
        white("M5 12L7 10L11 14L17 7L19 9L11 18Z")
    }
    glyph("auto_awesome") {
        solid("M10 4Q11 12 18 13Q11 14 10 22Q9 14 2 13Q9 12 10 4Z")
        shape("M18 2Q18 6 22 6Q18 6 18 10Q18 6 14 6Q18 6 18 2Z")
        accent("M19 15Q19 18 22 18Q19 18 19 21Q19 18 16 18Q19 18 19 15Z")
    }
}
