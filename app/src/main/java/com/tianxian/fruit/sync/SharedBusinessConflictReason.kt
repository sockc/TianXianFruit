package com.tianxian.fruit.sync

/** Static allowlist: never present arbitrary server response bodies or identifiers. */
internal fun sharedBusinessConflictReason(detail:String):String? = when(detail){
    "Current business day only" -> "该入口仍限制当前营业日"
    "Invalid bound source set" -> "入账来源数量或身份不符合核对条件"
    "RC8 merge group required" -> "缺少精确匹配的共享汇总组"
    "Bound source set changed; retry after refresh" -> "共享来源集合已有变化"
    "Bound source owner or day changed" -> "入账来源归属或日期不一致"
    "Bound source sharing stopped; preserve posted amounts" -> "原共享授权已停止，已入账金额受到保护"
    "Bound source posting stopped; preserve posted amounts" -> "原引用设置已停止或生效日期不符，已入账金额受到保护"
    "Bound source deleted or moved; preserve posted amounts pending reconciliation" -> "原营业已删除或移动，需核对已入账金额"
    "Source version regressed" -> "原营业版本倒退"
    "Target missing" -> "本账本汇总营业不存在"
    "Target identity/version changed" -> "本账本汇总营业身份或版本变化"
    "Aggregate scope changed" -> "共享汇总组日期或位置不一致"
    "Aggregate changed outside sharing; manual reconciliation required" -> "汇总记录曾在共享事务之外修改，需人工核对"
    "All bound originals must be retained; retraction not supported" -> "原入账来源集合不完整"
    "Invalid own baseline" -> "本人营业基线格式不正确"
    "Own business evidence unsupported" -> "本人营业基线与位置、金额或收款人资料不一致"
    "Pure shared lifecycle unavailable" -> "纯共享营业权限未开启"
    "Pure shared baseline invalid" -> "纯共享营业零基线不一致"
    "Pure shared baseline collector invalid" -> "纯共享营业基线收款人不一致"
    "Mapped collector unavailable" -> "映射收款人已不可用"
    "Invalid posted subtotal","Invalid posted own subtotal" -> "本人营业额与共享入账金额不一致"
    "Too many own collectors for bounded list" -> "可用收款人超过核对范围"
    "Sharing revision changed" -> "共享授权版本发生变化"
    else -> null
}
