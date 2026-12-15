package com.yubrae.app.ui.components

internal fun LedgerGlyphs.market() {
    // 三餐与外带
    glyph("breakfast_egg") {
        shape("M3 11C4 6 8 2 13 3C19 4 17 7 20 10C25 16 19 23 13 21C7 19 0 20 3 11Z")
        solid("M7 12C7 5 17 5 17 12C17 19 7 19 7 12Z")
        shine("M10 11L11 10")
    }
    glyph("lunch_bento") {
        shape("M5 5H19Q22 5 22 8V17Q22 20 19 20H5Q2 20 2 17V8Q2 5 5 5Z")
        solid("M13 5H19Q22 5 22 8V12H13Z")
        line("M13 12V20M16 17L19 15")
        fill("M5 12C5 8 10 8 10 12C10 16 5 16 5 12Z")
    }
    glyph("dinner_bowl") {
        solid("M13 2C11 7 16 9 19 7C15 15 5 8 10 3Z")
        shape("M3 13H21Q20 21 12 21Q4 21 3 13Z")
        line("M9 21H15M4 16H20")
    }
    glyph("snack_bag") {
        solid("M4 3H20Q17 12 20 21H4Q7 12 4 3Z")
        line("M5 6H19M5 18H19")
        white("M8 13Q7 8 12 8Q18 8 15 13Q12 18 8 13Z")
        accent("M10 14Q16 10 16 13Q15 17 10 14Z")
    }
    glyph("lunch_dining") {
        solid("M6 12C6 3 17 3 17 12C17 21 6 21 6 12Z")
        shape("M9 12C9 7 14 7 14 12C14 17 9 17 9 12Z")
        line("M2 4V8Q3.5 10 5 8V4M3.5 9V20M21 20V4Q18 7 19 13H21")
    }
    glyph("fastfood") {
        solid("M3 10C3 1 21 1 21 10ZM3 15H21Q21 20 17 20H7Q3 20 3 15Z")
        shape("M4 10H20C23 10 23 15 20 15H4C1 15 1 10 4 10Z")
        line("M7 10L11 13L15 10")
        shine("M8 7H8.5M13 6H13.5")
    }
    glyph("local_pizza") {
        shape("M3 9L10 4L21 7L4 21Z")
        solid("M3 10V6Q11 0 21 7L18 10Q11 5 3 10Z")
        fill("M6 13C6 10 10 10 10 13C10 16 6 16 6 13ZM11 10C11 8 14 8 14 10C14 12 11 12 11 10Z")
    }
    glyph("breakfast_dining") {
        shape("M3 13Q3 10 9 6Q8 2 12 4Q16 2 15 6Q21 10 21 13Z")
        line("M10 6L8 10M14 6L16 10")
        solid("M2 13H22L19 21H5Z")
        shine("M7 16L8 18M12 16V18M17 16L16 18")
    }
    glyph("brunch_dining") {
        solid("M5 12C0 10 2 3 8 3H16C22 3 24 10 19 12V21H5Z")
        shape("M9 10L14 9L15 14L10 15Z")
        shine("M8 18H15")
    }
    glyph("dinner_dining") {
        line("M7 21L11 12M4 20L10 22M17 21L13 12M14 22L20 20")
        shape("M4 4L12 7L10 12C8 16 1 13 2.5 9ZM20 4L12 7L14 12C16 16 23 13 21.5 9Z")
        fill("M4 8L10 10C8 15 2 12 4 8ZM20 8L14 10C16 15 22 12 20 8Z")
        line("M12 2V3")
    }
    glyph("rice_bowl") {
        shape("M4 11Q3 8 6 8Q6 5 9 5Q12 2 15 5Q18 5 18 8Q21 8 20 11Z")
        solid("M2 11H22Q21 20 12 20Q3 20 2 11Z")
        shine("M6 14H18")
        line("M9 21H15M9 8H9.2M13 7H13.2")
    }
    glyph("soup_kitchen") {
        line("M2 13H6M18 13H22M14 12L19 3M8 8C10 6 7 5 9 3")
        solid("M4 10H20V17Q20 21 16 21H8Q4 21 4 17Z")
        shape("M4 10Q12 7 20 10Q12 14 4 10Z")
        shine("M7 15V17")
    }
    glyph("bento") {
        line("M9 7V5Q9 3 11 3H13Q15 3 15 5V7")
        solid("M4 7H20V18Q20 21 17 21H7Q4 21 4 18Z")
        shape("M3 7H21V10H3Z")
        line("M4 15H20M12 10V15")
        shine("M10 18H14")
    }
    glyph("outdoor_grill") {
        line("M8 21L11 15M13 15L16 21M2 11H22")
        solid("M4 11H20C20 20 4 20 4 11Z")
        solid("M8 11Q6 8 9 5L10 7Q12 6 12 2Q18 6 16 11Z")
    }
    glyph("takeout_dining") {
        shape("M4 8L7 3H17L20 8L18 21H6Z")
        solid("M4 8H20L18 21H6Z")
        line("M4 8L10 14M20 8L14 14")
        white("M9 14C9 10 15 10 15 14C15 18 9 18 9 14Z")
    }

    // 饮品、小吃与夜宵
    glyph("coffee") {
        line("M13 8L16 2H19")
        solid("M5 8H19L17 21H7Z")
        shape("M4 6H20V9H4Z")
        ink("M8 16C8 14 11 14 11 16C11 18 8 18 8 16ZM12 17C12 15 15 15 15 17C15 19 12 19 12 17ZM11 13C11 11 14 11 14 13C14 15 11 15 11 13Z")
    }
    glyph("icecream") {
        shape("M6 10H18L12 22Z")
        solid("M5 9C5 0 19 0 19 9C22 12 17 14 15.5 12Q12 15 8.5 12C7 14 2 12 5 9Z")
        shine("M8.5 8Q9 6 11 6")
    }
    glyph("wine_bar") {
        line("M12 14V21M7 21H17")
        shape("M6 3H18V9C18 17 6 17 6 9Z")
        fill("M7 8Q9 7 12 8Q15 9 17 8C17 16 7 16 7 8Z")
    }
    glyph("free_breakfast") {
        line("M3 19H21M5 11Q2 6 2 8L3 13Q3 16 8 16M18 10C23 7 23 16 18 16")
        solid("M12 7C21 7 21 19 15 19H9C3 19 3 7 12 7Z")
        shape("M7 9Q12 2 17 9Z")
        line("M12 6V3M10 3H14")
        shine("M8.5 13V14")
    }
    glyph("cookie") {
        solid("M21 12C21 24 3 25 3 13C2 7 7 2 13 3Q13 7 17 7Q17 12 21 12Z")
        ink("M7 10C7 7 11 7 11 10C11 13 7 13 7 10ZM13 15C13 12 17 12 17 15C17 18 13 18 13 15Z")
        line("M8 16H8.5M19 4H19.5")
    }
    glyph("egg_alt") {
        solid("M4 13Q2 7 7 8Q8 2 12 8Q17 1 17 8Q23 8 20 13Z")
        line("M12 12L9 9M15 12L16 10")
        shape("M2 12H22Q20 21 12 21Q4 21 2 12Z")
        fill("M7 15H17Q12 21 7 15Z")
    }
    glyph("tapas") {
        line("M3 21L21 3")
        solid("M11 16C11 21 4 21 4 16C4 11 11 11 11 16ZM21 7C21 12 14 12 14 7C14 2 21 2 21 7Z")
        shape("M16 12C16 17 8 17 8 12C8 7 16 7 16 12Z")
    }
    glyph("sports_bar") {
        line("M13 10L20 3M10 10L16 2")
        solid("M4 10H20L18 21H6Z")
        shape("M5 10C-1 8 6 2 9 7C11 3 17 5 15 10Z")
        shine("M9 14H15M10 17H14")
    }
    glyph("liquor") {
        solid("M9 3H15V8Q20 9 20 13V21H4V13Q4 9 9 8Z")
        shape("M8 2H16V6H8ZM4 14L20 11V16L4 19Z")
    }

    // 通勤与旅行
    glyph("electric_car") {
        shape("M4 13L7 7H14L18 13Z")
        solid("M2 12H20L22 15V18H2Z")
        shape("M4 18C4 14 9 14 9 18C9 22 4 22 4 18ZM15 18C15 14 20 14 20 18C20 22 15 22 15 18Z")
        ink("M15 2L8 10H12L10 15L18 6H14Z")
    }
    glyph("directions_bus") {
        solid("M2 8Q2 5 5 5H18Q21 5 21 9L22 17H2Z")
        shape("M2 8H21V13H2ZM4 17C4 14 9 14 9 17C9 21 4 21 4 17ZM15 17C15 14 20 14 20 17C20 21 15 21 15 17Z")
        line("M8 8V13M15 8V17")
    }
    glyph("two_wheeler") {
        line("M14 5H17L19 15M4 9H9")
        shape("M2 17C2 12 9 12 9 17C9 22 2 22 2 17ZM15 17C15 12 22 12 22 17C22 22 15 22 15 17Z")
        solid("M2 15Q3 10 8 11L10 14H13L16 8L18 10L15 17H11L9 15Z")
        solid("M18 5L21 4V8L18 7Z")
    }
    glyph("directions_boat") {
        line("M12 6V2M2 21Q4 19 7 21Q9 23 12 21Q15 19 17 21Q19 23 22 21")
        shape("M6 13V6H18V13Z")
        solid("M2 13L12 10L22 13L19 18H5Z")
        line("M12 10V18")
    }
    glyph("build") {
        solid("M14 3L13 7L17 11L21 9C20 14 17 15 14 14L7 21C4 23 1 19 3 17L10 10Q8 5 14 3Z")
        shine("M6 18L9 15")
    }
    glyph("luggage") {
        line("M9 8V6Q9 4 11 4H13Q15 4 15 6V8")
        solid("M5 8H19Q22 8 22 11V17Q22 20 19 20H5Q2 20 2 17V11Q2 8 5 8Z")
        line("M6 8V20M18 8V20")
        white("M9 12L14 11L15 15L10 16Z")
    }
    glyph("ev_station") {
        line("M8 8V3M16 8V3M12 18V22")
        solid("M5 8H19V12C19 21 5 21 5 12Z")
        white("M13 9L9 13H12L11 16.5L15 12H12Z")
    }
    glyph("toll") {
        solid("M3 11H9V21H3ZM7 11L20 3L22 6L9 14Z")
        line("M2 21H11M11 9L13 11M16 6L18 8M14 17H22")
        shine("M6 14V15")
    }
    glyph("tram") {
        line("M5 3H19M12 3V7M3 21H21")
        solid("M5 11Q5 7 9 7H15Q19 7 19 11V17H5Z")
        shape("M5 11H19V14H5Z")
        line("M8 17V19M16 17V19")
    }
    glyph("electric_scooter") {
        line("M13 4H18L20 17M6 18H14L19 13")
        solid("M2 18C2 14 8 14 8 18C8 22 2 22 2 18ZM16 18C16 14 22 14 22 18C22 22 16 22 16 18Z")
        fill("M10 3L4 10H8L7 15L13 8H9Z")
    }
    glyph("airplane_ticket") {
        shape("M2 6H22V18H2V14C5 14 5 10 2 10Z")
        solid("M17 6H22V18H17Z")
        line("M7 11V13M7 12H15M10 9L12 12L10 15")
    }

    // 商超与寄递
    glyph("store") {
        shape("M4 10H20V21H4Z")
        solid("M2 11L5 4H19L22 11Q19 15 15 11Q12 15 9 11Q5 15 2 11Z")
        line("M10 21V16H14V21")
    }
    glyph("loyalty") {
        solid("M5 5H19Q22 5 22 8V16Q22 19 19 19H5Q2 19 2 16V8Q2 5 5 5Z")
        white("M5 11L8 10.5L9 8L10 10.5L13 11L11 13L11.5 16L9 14.5L6 16L7 13Z")
        line("M15 10H19M15 14H17")
    }
    glyph("add_shopping_cart") {
        line("M2 5H5L7 17H20M12 6H18M15 3V9")
        solid("M6 11H22L20 16H7Z")
        ink("M7 20C7 17.5 11 17.5 11 20C11 22.5 7 22.5 7 20ZM16 20C16 17.5 20 17.5 20 20C20 22.5 16 22.5 16 20Z")
    }
    glyph("local_convenience_store") {
        shape("M4 10H20V21H4Z")
        solid("M2 4H22V10H2Z")
        line("M13 21V14H17V21M4 17H10V14H4")
        shine("M6 7H11")
    }
    glyph("inventory_2") {
        solid("M3 4H21V20H3Z")
        shape("M9 4H15V12L12 10L9 12Z")
        shine("M6 16H10")
    }
    glyph("qr_code_scanner") {
        line("M2 8V3H7M17 3H22V8M2 16V21H7M17 21H22V16")
        fill("M6 6H11V11H6ZM13 6H18V11H13ZM6 13H11V18H6ZM13 13H18V18H16V15H13Z")
        line("M3 12H21")
    }
    glyph("local_post_office") {
        solid("M3 10H21V21H3Z")
        shape("M10 10H14V15H10Z")
        line("M19 10Q19 5 14 5H5M8 2L5 5L8 8")
    }

    // 鞋服与洗护
    glyph("sport_shoe") {
        solid("M3 8Q3 6 6 8Q9 9 11 5L17 11Q22 12 22 16V19H2Z")
        shape("M2 15H22V19H2Z")
        line("M13 7L11 9M15 9L13 11")
    }
    glyph("personal_care") {
        line("M7 7V3M4 3H10L12 4")
        solid("M2 11Q2 7 7 7Q12 7 12 11V21H2Z")
        shape("M14 5H22L20 17H16Z")
        solid("M16 17H20V21H16Z")
        shine("M5 13H9")
    }
}
