package com.example.StocktKtService.service.reptilecallv2

import com.example.StocktKtService.client.reptilecallv2.AkshareClient
import com.example.StocktKtService.common.exception.BizException
import com.example.StocktKtService.common.extension.logger
import com.example.StocktKtService.model.reptilecall.SyncResult
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryClassifyEntity
import com.example.StocktKtService.mybatis.entity.reptilecallv2.StockIndustryMemberEntity
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIndustryClassifyMapper
import com.example.StocktKtService.mybatis.mapper.reptilecallv2.StockIndustryMemberMapper
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 申万行业 v2 的同步：行业分类树（index_classify）+ 当前成分股（index_member_all, is_new=Y）。
 *
 * 三个入口：
 *  - [syncIndustryAll]：任务 INDUSTRY 的唯一入口，依次执行下面两个方法（先分类树、再当前成分股），合并结果返回；
 *  - [syncIndustryClassify]：`GET /api/v2/stocks/get-industry-classify` 全量拉整棵分类树（约 300~400 行，远低于上限 6000）；
 *  - [syncIndustryMember]：`GET /api/v2/stocks/get-industry-member` 固定传 isNew=Y 只拉当前最新归属（约 5500 行，低于上限 10000）。
 *
 * 写入策略是「同一事务内整表替换（DELETE + 批量 INSERT）」，不是 upsert：
 * 上游给的是当前快照，旧节点 / 已调出的行业归属不会再出现在本次结果里，纯 upsert 会把过期数据留在表里。
 * 全量替换后表内数据严格等于上游本次快照；HTTP 调用在事务外，事务只包本地 DELETE + INSERT（符合项目约定）。
 *
 * 截断保护：上游 data.truncated=true 说明行数触及单次上限（分类 6000 / 成分 10000），数据可能不完整；
 * 此时直接抛错、不碰原表（保留上一版完整快照），绝不把截断数据当全量写入。
 *
 * 不加 @Transactional：方法体里有读超时 60s 的 HTTP 调用，包事务会占住 Hikari 连接（池子只有 10 个）。
 */
@Service("industrySyncServiceV2")
class IndustrySyncService(
    private val akshareClient: AkshareClient,
    private val classifyMapper: StockIndustryClassifyMapper,
    private val memberMapper: StockIndustryMemberMapper,
    transactionManager: PlatformTransactionManager
) {

    private val log = logger()

    /** 本地事务模板：只包整表替换的 DELETE + 批量 INSERT，不包上游 HTTP 调用 */
    private val tx = TransactionTemplate(transactionManager)

    /**
     * 单机互斥标记（分类 / 成分各自独立）：一次同步拉全量并整表替换，重复触发只会放大上游压力。
     * 仅对单实例有效，多实例部署要换分布式锁。
     */
    private val classifying = AtomicBoolean(false)
    private val memberSyncing = AtomicBoolean(false)

    /**
     * 一次同步申万行业全部数据（任务 INDUSTRY 的唯一入口）：先分类树、再当前成分股。
     *
     * 两次上游调用 + 两次整表替换顺序执行（各自幂等、各自事务），任一失败直接抛出：
     *  - 任一段上游返回空列表（total=0）直接按失败抛错，绝不把空快照当成功结束；
     *  - 中途失败时前一段已替换的表保持新快照，任务重跑会把两段一起重做（整表替换幂等）。
     * 返回的 total/saved/skipped 是分类 + 成分两段之和，供任务明细统计。
     */
    fun syncIndustryAll(): SyncResult {
        val start = System.currentTimeMillis()
        val classify = syncIndustryClassify()
        if (classify.total == 0) {
            throw BizException.upstreamError("上游返回空申万行业分类数据，本次没有写入任何数据")
        }
        val member = syncIndustryMember()
        if (member.total == 0) {
            throw BizException.upstreamError("上游返回空申万行业成分股数据，本次没有写入任何数据")
        }
        return SyncResult(
            total = classify.total + member.total,
            saved = classify.saved + member.saved,
            skipped = classify.skipped + member.skipped,
            batches = classify.batches + member.batches,
            costMs = System.currentTimeMillis() - start
        )
    }

    /**
     * 全量同步申万行业分类（一级 / 二级 / 三级行业树）。
     *
     * 不传任何过滤参数（走上游默认版本与全部级别），一次拉整棵分类树。
     * 过滤口径（只为能入库，不做字段整形）：
     *  - index_code 为空跳过：它是唯一键且 NOT NULL；
     *  - industry_name / level 为空跳过：两列 NOT NULL；
     *  - 同一批按 index_code 去重（唯一键 uk_index_code 不允许同批重复）。
     * 已入库字段原样保留（industry_code / parent_code / is_pub 为 null 就存 NULL）。
     */
    fun syncIndustryClassify(): SyncResult {
        if (!classifying.compareAndSet(false, true)) {
            throw BizException.conflict("申万行业分类(v2)同步正在执行中，请稍后再试")
        }
        try {
            val start = System.currentTimeMillis()

            // 1) 拉取：一次全量分类树
            val data = akshareClient.getIndustryClassify()

            // 2) 截断保护：触及上游单次上限说明数据不完整，直接失败且不碰原表
            if (data.truncated == true) {
                throw BizException.upstreamError(
                    "申万行业分类(v2)返回行数触及上游单次上限（total=${data.total ?: 0}），数据可能不完整，已中止同步"
                )
            }

            // 3) 可入库过滤 + 去重
            val raw = data.items ?: emptyList()
            val rows = raw.asSequence()
                .map { it.indexCode?.trim().orEmpty() to it }
                .filter { (indexCode, item) ->
                    indexCode.isNotEmpty() && !item.industryName.isNullOrBlank() && !item.level.isNullOrBlank()
                }
                .distinctBy { (indexCode, _) -> indexCode }
                .map { (indexCode, item) ->
                    StockIndustryClassifyEntity(
                        indexCode = indexCode,
                        industryCode = item.industryCode,
                        industryName = item.industryName.orEmpty(),
                        level = item.level.orEmpty().trim(),
                        parentCode = item.parentCode,
                        isPub = item.isPub
                    )
                }
                .toList()

            log.info(
                "申万行业分类(v2)整形完成 raw={} 可入库={} 跳过={}",
                raw.size, rows.size, raw.size - rows.size
            )

            // 4) 空数据保护：上游抽风返回空时直接返回，绝不执行 DELETE（避免把已有分类树清空）
            if (rows.isEmpty()) {
                log.warn("上游返回空申万行业分类(v2)，跳过落库 raw={}", raw.size)
                return SyncResult(
                    total = raw.size,
                    saved = 0,
                    skipped = raw.size,
                    batches = 0,
                    costMs = System.currentTimeMillis() - start
                )
            }

            // 5) 整表替换：同一事务里 DELETE + 分批 INSERT（失败自动回滚，旧数据不丢）
            val batches = rows.chunked(BATCH_SIZE)
            tx.executeWithoutResult {
                classifyMapper.deleteAll()
                batches.forEach { classifyMapper.insertBatch(it) }
            }

            val cost = System.currentTimeMillis() - start
            log.info(
                "申万行业分类(v2)落库完成 total={} saved={} skipped={} batches={} table_rows={} cost={}ms",
                raw.size, rows.size, raw.size - rows.size, batches.size,
                classifyMapper.countAll(), cost
            )
            return SyncResult(
                total = raw.size,
                saved = rows.size,
                skipped = raw.size - rows.size,
                batches = batches.size,
                costMs = cost
            )
        } finally {
            classifying.set(false)
        }
    }

    /**
     * 全量同步申万行业当前成分股（当前最新行业归属）。
     *
     * 固定传 is_new=Y：只拉当前最新归属（约 5500 行，一次拉完，不需要水位 / 分批）；
     * 不传 is_new 的上游全量历史可能超过单次 10000 行上限（truncated=true），且股票分析只用当前归属。
     * 同 [syncIndustryClassify]，整表替换 + truncated 保护 + 空数据不清表。
     *
     * 过滤口径：
     *  - ts_code 为空跳过（NOT NULL 且是查询主键）；
     *  - 按 (ts_code, l3_code, in_date) 去重（同一股票同一三级归属同一纳入日期的重复行只留一条）。
     */
    fun syncIndustryMember(): SyncResult {
        if (!memberSyncing.compareAndSet(false, true)) {
            throw BizException.conflict("申万行业成分股(v2)同步正在执行中，请稍后再试")
        }
        try {
            val start = System.currentTimeMillis()

            // 1) 拉取：只取当前最新成分（is_new=Y）
            val data = akshareClient.getIndustryMember(isNew = IS_NEW_Y)

            // 2) 截断保护
            if (data.truncated == true) {
                throw BizException.upstreamError(
                    "申万行业成分股(v2)返回行数触及上游单次上限（total=${data.total ?: 0}），数据可能不完整，已中止同步"
                )
            }

            // 3) 可入库过滤 + 去重
            val raw = data.items ?: emptyList()
            val rows = raw.asSequence()
                .filter { !it.tsCode.isNullOrBlank() }
                .distinctBy { item ->
                    Triple(
                        item.tsCode?.trim().orEmpty(),
                        item.l3Code?.trim().orEmpty(),
                        item.inDate?.trim().orEmpty()
                    )
                }
                .map { item ->
                    StockIndustryMemberEntity(
                        tsCode = item.tsCode?.trim().orEmpty(),
                        name = item.name,
                        l1Code = item.l1Code,
                        l1Name = item.l1Name,
                        l2Code = item.l2Code,
                        l2Name = item.l2Name,
                        l3Code = item.l3Code,
                        l3Name = item.l3Name,
                        inDate = item.inDate,
                        outDate = item.outDate,
                        isNew = item.isNew?.trim()?.uppercase()
                    )
                }
                .toList()

            log.info(
                "申万行业成分股(v2)整形完成 raw={} 可入库={} 跳过={}",
                raw.size, rows.size, raw.size - rows.size
            )

            // 4) 空数据保护：不清空已有快照
            if (rows.isEmpty()) {
                log.warn("上游返回空申万行业成分股(v2)，跳过落库 raw={}", raw.size)
                return SyncResult(
                    total = raw.size,
                    saved = 0,
                    skipped = raw.size,
                    batches = 0,
                    costMs = System.currentTimeMillis() - start
                )
            }

            // 5) 整表替换：同一事务里 DELETE + 分批 INSERT（旧归属靠这次全量替换清掉）
            val batches = rows.chunked(BATCH_SIZE)
            tx.executeWithoutResult {
                memberMapper.deleteAll()
                batches.forEach { memberMapper.insertBatch(it) }
            }

            val cost = System.currentTimeMillis() - start
            log.info(
                "申万行业成分股(v2)落库完成 total={} saved={} skipped={} batches={} table_rows={} cost={}ms",
                raw.size, rows.size, raw.size - rows.size, batches.size,
                memberMapper.countAll(), cost
            )
            return SyncResult(
                total = raw.size,
                saved = rows.size,
                skipped = raw.size - rows.size,
                batches = batches.size,
                costMs = cost
            )
        } finally {
            memberSyncing.set(false)
        }
    }

    private companion object {
        /** 单批插入条数：500 行 × 11 列 SQL 约 55KB，远低于 max_allowed_packet */
        const val BATCH_SIZE = 500

        /** 只同步当前最新成分股（上游 is_new 参数） */
        const val IS_NEW_Y = "Y"
    }
}
