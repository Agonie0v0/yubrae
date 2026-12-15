package com.yubrae.app.ui.components

internal fun LedgerGlyphs.everyday() {
    // 餐饮
    glyph("restaurant") {
        shape("M2 16H22L19 20H5Z")
        line("M12 6V3M10 3H14")
        solid("M3.5 16C3.5 2.5 20.5 2.5 20.5 16Z")
        shine("M7.5 12Q8 10.5 10 9.5")
    }
    glyph("ramen_dining") {
        line("M9 10L19 2M13 11L22 4.5M9 21H15")
        shape("M4 11Q4 7 8 7Q11 3 15 7Q19 7 20 11Z")
        solid("M2.5 11H21.5C20.5 23 3.5 23 2.5 11Z")
        shine("M7 14.5Q8 16 10 16.5")
    }
    glyph("delivery_dining") {
        line("M9 8V5Q9 3 11 3H16Q18 3 18 5V8M2 11H6M3 15H5")
        solid("M6 9H21L19 21H8Z")
        shape("M6 7H21Q22 7 22 8V10H5V8Q5 7 6 7Z")
        white("M11 10.8H16V16L13.5 14.5L11 16Z")
    }
    glyph("local_cafe") {
        line("M7 6C9 5 6 4 8 2M12 6C14 5 11 4 13 2M17 10H19C23 10 22 16 16 16M3 21H20")
        solid("M3 9H17V12C17 21 3 21 3 12Z")
        shine("M6.5 12Q6.5 14 8 15")
    }
    glyph("bakery_dining") {
        solid("M5 11H19L17 21H7Z")
        shine("M10 15L10.5 18M14 15L13.5 18")
        shape("M6 13C2 13 2 8 5 8Q5 5 9 5H15Q19 5 19 8C22 8 22 13 18 13Q16 13 15 12Q12 15 9 12Q8 13 6 13Z")
        solid("M9.5 5C9.5 1 14.5 1 14.5 5C14.5 8 9.5 8 9.5 5Z")
    }
    glyph("local_grocery_store") {
        line("M12 9Q12 5 9 3")
        accent("M12 7Q12.5 2 19 2Q18 7 12 7Z")
        solid("M12 8C7 5 2 9 4 15Q6 23 12 20.5Q18 23 20 15C22 9 17 5 12 8Z")
        shine("M7 14Q6.5 12 8.5 11")
    }
    glyph("kitchen") {
        shape("M6 13L4 6C3 2 8 1 9 5L12 12M11 12Q9 7 13 7C13 2 20 2 19 7Q23 10 18 13")
        line("M5 7L7 6M15 12L17 8M2 12H22")
        solid("M3 12H21L19 19Q18.5 21 16 21H8Q5.5 21 5 19Z")
        shine("M8.5 15.5L9 18M12 15.5V18M15.5 15.5L15 18")
    }
    glyph("local_bar") {
        line("M8 6C10 5 7 4 9 3M14 6C16 5 13 4 15 3M2 11V14H5M22 11V14H19M7 21H17")
        solid("M5 11H19V15Q19 19 15 19H9Q5 19 5 15Z")
        shape("M5 11C5 7 19 7 19 11C19 15 5 15 5 11Z")
        line("M14 8.5C16 11 8 11 10 13.5")
    }
    glyph("emoji_food_beverage") {
        solid("M6 3H11V8C11 10 14 10 14 13V21H3V13C3 10 6 10 6 8Z")
        shape("M3 13H14V18H3Z")
        line("M6 6H11M17.5 16V21M15 21H20")
        shape("M14 8H21V12C21 17 14 17 14 12Z")
        accent("M15 11H20V12C20 15.5 15 15.5 15 12Z")
    }

    // 交通
    glyph("directions_car") {
        shape("M4 11L6 5Q6.5 4 8 4H16Q17.5 4 18 5L20 11Z")
        ink("M3 16H7V19Q7 21 5 21Q3 21 3 19ZM17 16H21V19Q21 21 19 21Q17 21 17 19Z")
        solid("M3 13Q3 10 6 10H18Q21 10 21 13V18H3Z")
        shine("M6 13.5L8 14M18 13.5L16 14")
        line("M2 9L4 10M22 9L20 10")
    }
    glyph("subway") {
        line("M9 17L5 22M15 17L19 22M7 20H17")
        solid("M4.5 7Q4.5 2 12 2Q19.5 2 19.5 7V14Q19.5 17 16.5 17H7.5Q4.5 17 4.5 14Z")
        shape("M4.5 6H19.5V11H4.5Z")
        line("M12 6V11M8 14H8.5M15.5 14H16")
    }
    glyph("local_taxi") {
        solid("M9 7L10 3H14L15 7Z")
        shape("M4 12L7 6H15L19 12Z")
        line("M11 6V12")
        solid("M2 13Q2 11 4 11H19Q22 11 22 14V17H2Z")
        shape("M4 17.5C4 14 9 14 9 17.5C9 21 4 21 4 17.5ZM15 17.5C15 14 20 14 20 17.5C20 21 15 21 15 17.5Z")
        white("M10 12H12V14H10ZM12 14H14V16H12Z")
    }
    glyph("pedal_bike") {
        solid("M2 16C2 11 9.5 11 9.5 16C9.5 21 2 21 2 16ZM14.5 16C14.5 11 22 11 22 16C22 21 14.5 21 14.5 16Z")
        line("M5.5 16L9 9H16L12 16H5.5ZM12 16L8 6M6 6H10M18.5 16L15 5H18.5")
        shine("M5.7 16H5.8M18.2 16H18.3")
    }
    glyph("train") {
        solid("M3 6H9Q13 6 16 9L21 14C23 16 21 17 17 17H3Z")
        shape("M9 6Q13 6 16 9L19 12H13Z")
        shine("M5.5 13H9")
        line("M2 20H21M6 9.5H7")
    }
    glyph("local_gas_station") {
        line("M2 21H16M14 12H15Q17 12 17 14V16Q17 18 19 18Q21 18 21 16V9L17 5")
        solid("M4 21V5Q4 3 6 3H12Q14 3 14 5V21Z")
        shape("M4 6H14V11H4Z")
        white("M10 12.5L6 16.5H9L8 19.5L12 15.5H9Z")
    }
    glyph("local_parking") {
        line("M12 16V22M8 22H16")
        solid("M5 2.5H19Q21 2.5 21 4.5V15Q21 17 19 17H5Q3 17 3 15V4.5Q3 2.5 5 2.5Z")
        shine("M9.5 14V6H13C16.5 6 16.5 11 13 11H9.5")
    }
    glyph("local_car_wash") {
        shape("M3 15L5 9Q5.5 8 7 8H12L15 15Z")
        solid("M2 15Q2 13 4 13H15V19H2Z")
        line("M4 19V21M2 12L4 13")
        shine("M5 16H7")
        shape("M19 3L16 6L18 8L21.5 5C23 9 21 13 17 13L12 20C10 22.5 6.5 20 8.5 17.5L14.5 10.5C12 6 15.5 2 19 3Z")
    }

    // 购物
    glyph("shopping_bag") {
        solid("M5 8H19L21 19Q21 21 19 21H5Q3 21 3 19Z")
        line("M8 10V7C8 1 16 1 16 7V10")
        white("M12 18C4 13 10 11 12 13C14 11 20 13 12 18Z")
    }
    glyph("local_mall") {
        shape("M7 2H15Q18 2 18 5V19Q18 22 15 22H7Q4 22 4 19V5Q4 2 7 2Z")
        fill("M5 6H17V16H5Z")
        line("M10 19H12M9 4.5H13")
        shape("M12 10L22 14L18 15L21 19L19 21L15 17L14 21Z")
    }
    glyph("shopping_cart") {
        line("M2 4H5L8 16H19")
        solid("M6 7H22L20 13H7.5Z")
        shine("M10.5 10H17.5")
        ink("M7 19.5C7 17 11 17 11 19.5C11 22 7 22 7 19.5ZM15 19.5C15 17 19 17 19 19.5C19 22 15 22 15 19.5Z")
    }
    glyph("weekend") {
        line("M6 3H14L16 4M9 3V7")
        solid("M4 13Q4 10 7 9V7H11V9Q14 10 14 13V19Q14 21 12 21H6Q4 21 4 19Z")
        shape("M12 14H20V19Q20 21 18 21H14Q12 21 12 19Z")
        line("M16 14Q16 10 20 9M16 14L15 11")
        shine("M7.5 14V17")
    }
    glyph("local_shipping") {
        solid("M3 7L12 3L21 7V17L12 21L3 17Z")
        shape("M3 7L12 3L21 7L12 11Z")
        line("M12 11V21M7.5 5L16.5 9V13")
        shine("M6 14L8.5 15")
    }

    // 服饰美妆
    glyph("style") {
        solid("M7 4L10 3Q12 7 14 3L17 4Q15 7 18 9L15 11Q19 15 20 20Q12 23 4 20Q5 15 9 11L6 9Q9 7 7 4Z")
        white("M9 10H15V12H9Z")
        line("M10 15L9 18M14 15L15 18")
    }
    glyph("checkroom") {
        solid("M9 3Q12 7 15 3L19 5L22 10L18 12L17 10V21H7V10L6 12L2 10L5 5Z")
        line("M7 4Q12 11 17 4")
        white("M12 10H15.5V13L13.75 14L12 13Z")
    }
    glyph("face_retouching_natural") {
        solid("M5 12V6Q5 5 7 4L10 2Q11 2 11 4V12Z")
        shape("M4 10H12V15H4Z")
        solid("M3 14H13V21H3ZM16 9H21V21H16Z")
        shine("M6 17V18M18.5 12V15")
    }
    glyph("content_cut") {
        shape("M10 13L20 2Q22 6 18 9L12 15ZM14 13L4 2Q2 6 6 9L12 15Z")
        line("M9 15.5L15 10M15 15.5L9 10")
        solid("M3 18C3 13.5 10 13.5 10 18C10 22.5 3 22.5 3 18ZM14 18C14 13.5 21 13.5 21 18C21 22.5 14 22.5 14 18Z")
        shine("M6 18H7M17 18H18M12 12H12.1")
    }
    glyph("diamond") {
        solid("M2 10L7 4H17L22 10L12 21Z")
        shape("M8 10L12 4L16 10Z")
        line("M2 10H22M8 10L12 21L16 10")
    }

    // 数码家电
    glyph("devices") {
        line("M10 17V21M6 21H14")
        solid("M4 4H18Q20 4 20 6V15Q20 17 18 17H4Q2 17 2 15V6Q2 4 4 4Z")
        shine("M6 9L8 7M8 11L11 8")
        shape("M16 9H20Q22 9 22 11V19Q22 21 20 21H16Q14 21 14 19V11Q14 9 16 9Z")
        line("M17.5 18H18.5")
    }
    glyph("laptop_mac") {
        solid("M4 16V7Q4 5 6 5H18Q20 5 20 7V16Z")
        shine("M9 11L11 9M12 13L15 10")
        shape("M2 16H22Q22 20 19 20H5Q2 20 2 16Z")
    }
    glyph("headphones") {
        shape("M3 15V11C3 0 21 0 21 11V15H18V11C18 4 6 4 6 11V15Z")
        solid("M7 12Q8 12 8 13V20Q8 21 7 21C0 21 0 12 7 12ZM17 12Q16 12 16 13V20Q16 21 17 21C24 21 24 12 17 12Z")
        shine("M5 16V17M19 16V17")
    }
    glyph("tv") {
        line("M8 3L12 7L16 3M7 18L5 21M17 18L19 21")
        solid("M5 7H19Q22 7 22 10V16Q22 19 19 19H5Q2 19 2 16V10Q2 7 5 7Z")
        shape("M7 10H13Q15 10 15 13Q15 16 13 16H7Q5 16 5 13Q5 10 7 10Z")
        line("M18.5 11V11.5M18.5 14.5V15")
    }

    // 居住与生活服务
    glyph("home") {
        shape("M5 10L12 4L19 10V21H5Z")
        solid("M2 10L12 2L22 10L20 13L12 6.5L4 13Z")
        solid("M10 21V15C10 12 14 12 14 15V21Z")
    }
    glyph("cottage") {
        solid("M11 7C11 1 21 1 21 7Q21 13 14 12L12 14L13.5 15.5L11.5 17.5L10 16L8.5 17.5L10 19L8 21H3V17L11.5 9Z")
        shape("M15.5 6.5C15.5 4 19 4 19 6.5C19 9 15.5 9 15.5 6.5Z")
        shine("M6 17.5L11 12.5")
    }
    glyph("bolt") {
        shape("M5 3L8.5 5L12 3L15.5 5L19 3V21L15.5 19L12 21L8.5 19L5 21Z")
        solid("M13 6.5L8.5 13H11.5L11 17.5L15.5 10.5H12.5Z")
    }
    glyph("handyman") {
        shape("M4 3L7 5V8L17 18L15 20L5 10H3L2 6Z")
        solid("M12 17L15 14L20 18Q22.5 21 19 22L17.5 21.5Z")
        solid("M3 18L15 6L18 9L6 21Q3 23 3 18Z")
        shape("M9 5C13 1 16 2 19 5L22 8L18 12L14 7Q12 5 9 5Z")
    }
    glyph("wifi") {
        line("M6 6Q12 1 18 6M9 9Q12 6.5 15 9M12 12H12.1M3 16V10M21 16V10")
        solid("M5 15H19Q21 15 21 17V19Q21 21 19 21H5Q3 21 3 19V17Q3 15 5 15Z")
        shine("M6 18H7M10 18H11")
    }
    glyph("cleaning_services") {
        line("M13 10L19 2")
        solid("M10 9L16 13Q14 17 14 21Q6 21 2 16Q7 15 10 9Z")
        line("M6 19L8 17M10 20L11 18")
        accent("M6 2Q6 5.5 10 6Q6 6 6 10Q5.5 6 2 6Q5.5 5.5 6 2Z")
        fill("M19 11Q19 14 22 14Q19 14 19 17Q18.5 14 16 14Q19 13.5 19 11Z")
    }

    // 数字服务
    glyph("subscriptions") {
        solid("M5 5H19Q21 5 21 7V14Q21 16 19 16H5Q3 16 3 14V7Q3 5 5 5Z")
        white("M10 7V14L15.5 10.5Z")
        line("M6 19H18M9 22H15")
    }
    glyph("cloud_done") {
        solid("M2 7L8 11L12 4L16 11L22 7L19 19H5Z")
        line("M5 16H19")
        white("M10.5 12.5L12 10.5L13.5 12.5L12 14.5Z")
    }
    glyph("smart_toy") {
        line("M12 8V4M2 12V16M22 12V16")
        solid("M10.5 3.5C10.5 1.5 13.5 1.5 13.5 3.5C13.5 5.5 10.5 5.5 10.5 3.5Z")
        solid("M8 8H16Q20 8 20 12V16Q20 20 16 20H8Q4 20 4 16V12Q4 8 8 8Z")
        shape("M9 11H15C18 11 18 16 15 16H9C6 16 6 11 9 11Z")
        line("M10 13.5H10.1M14 13.5H14.1")
    }
    glyph("music_note") {
        solid("M9 6L21 3V15L18 16V8L12 9.5V17L9 18Z")
        solid("M4 19C3 15 11 13 12 17C13 21 5 23 4 19ZM13 16C12 12 20 10 21 14C22 18 14 20 13 16Z")
        shine("M7 18H8M16 15H17")
    }
    glyph("sports_esports") {
        solid("M8 6H16Q20 6 21 11L22 17C22 20 19 21 17 19L14 16H10L7 19C5 21 2 20 2 17L3 11Q4 6 8 6Z")
        shine("M6 11.5H10M8 9.5V13.5")
        line("M15 12.5H15.2M17.5 10H17.7")
    }

    // 休闲娱乐
    glyph("theater_comedy") {
        solid("M3 4Q12 8 21 4V10C21 16 16 21 12 21C8 21 3 16 3 10Z")
        line("M6.5 11Q8 8.5 9.5 11M14.5 11Q16 8.5 17.5 11")
        white("M7.5 13.5Q12 15 16.5 13.5C15 19 9 19 7.5 13.5Z")
    }
    glyph("movie") {
        solid("M3 10H21V19Q21 21 19 21H5Q3 21 3 19Z")
        shape("M3 10L2 6L20 2L21 6Z")
        line("M6 5L10 8M12 4L16 7")
        white("M10 12.5L15 15.5L10 18.5Z")
    }
    glyph("celebration") {
        solid("M2 22L6 8L16 18Z")
        shape("M4 15L5 11L13 19L9 20Z")
        line("M10 7Q13 4 10 2M14 10L17 7M17 14Q20 11 22 14")
        accent("M19 2L20 4L22 5L20 6L19 8L18 6L16 5L18 4Z")
        fill("M4 3H7V6H4ZM19 17H22V20H19Z")
    }
    glyph("fitness_center") {
        shape("M6 12L14 4L20 10L12 18Z")
        solid("M9 5L12 2L22 12L19 15ZM2 12L5 9L15 19L12 22Z")
        line("M16 3L21 8M3 16L8 21")
    }
    glyph("forest") {
        solid("M13 16L17 3L22 16Z")
        line("M17 16V20M2 20H22M7 3L9 6L11 3")
        solid("M2 20L9 6L16 20Z")
        shape("M6 20L9 14L12 20Z")
    }
}
