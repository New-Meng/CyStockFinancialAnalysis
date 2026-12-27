"""v2 现金流量表接口测试：用 dependency_overrides 换掉 tushare client，全流程不联网。"""

from __future__ import annotations

import unittest

import pandas as pd
from fastapi.testclient import TestClient

from app.api.deps import get_stock_service_v2
from app.main import app
from app.providers.tushare.client import CashflowParams, TuShareClientError
from app.schemas.v2.stock import CashflowItem
from app.services.v2.stock_service_v2 import StockServiceV2

PATH = "/api/v2/stocks/get-cashflow-statement"


def _cashflow_df() -> pd.DataFrame:
    # 一行 = 一只股票一个报告期的一种报表类型
    return pd.DataFrame(
        [
            {
                "ts_code": "600519.SH",
                "ann_date": "20261024",
                "f_ann_date": "20261024",
                "end_date": "20260930",
                "comp_type": "1",
                "report_type": "1",
                "end_type": "3",
                "net_profit": 6.5e10,
                "finan_exp": -1.2e9,
                "c_inf_fr_operate_a": 1.35e11,
                "st_cash_out_act": 8.0e10,
                "n_cashflow_act": 5.5e10,
                "stot_inflows_inv_act": 1.0e9,
                "stot_out_inv_act": 3.0e9,
                "n_cashflow_inv_act": -2.0e9,
                "stot_cash_in_fnc_act": None,
                "stot_cashout_fnc_act": 4.5e10,
                "n_cash_flows_fnc_act": -4.5e10,
                "n_incr_cash_cash_equ": 8.0e9,
                "update_flag": "1",
            },
            {
                "ts_code": "600519.SH",
                "ann_date": "20260425",
                "f_ann_date": "20260425",
                "end_date": "20260331",
                "comp_type": "1",
                "report_type": "2",
                "end_type": "1",
                "net_profit": 2.6e10,
                "n_cashflow_act": 1.8e10,
                "n_cash_flows_fnc_act": -1.5e10,
                "n_incr_cash_cash_equ": 3.0e9,
                "update_flag": "1",
            },
        ]
    )


class _FakeTuShareClient:
    """假 client：记录收到的参数，按预设返回或抛错。"""

    def __init__(self, df: pd.DataFrame | None = None, error: Exception | None = None):
        self._df = _cashflow_df() if df is None else df
        self._error = error
        self.last_params: CashflowParams | None = None

    def fetch_cashflow(self, params: CashflowParams) -> pd.DataFrame:
        if self._error is not None:
            raise self._error
        self.last_params = params
        return self._df


class CashflowApiV2Test(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(app)

    def _override(self, fake: _FakeTuShareClient) -> None:
        app.dependency_overrides[get_stock_service_v2] = lambda: StockServiceV2(
            client=fake
        )

    def tearDown(self) -> None:
        app.dependency_overrides.clear()

    def test_按ts_code返回现金流量表(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["code"], 0)
        self.assertEqual(body["msg"], "获取现金流量表成功")
        self.assertEqual(body["data"]["total"], 2)
        self.assertFalse(body["data"]["truncated"])

        first = body["data"]["items"][0]
        self.assertEqual(first["ts_code"], "600519.SH")
        self.assertEqual(first["end_date"], "20260930")
        self.assertEqual(first["report_type"], "1")
        self.assertEqual(first["n_cashflow_act"], 5.5e10)
        self.assertEqual(first["n_incr_cash_cash_equ"], 8.0e9)
        # 空值不输出 null
        self.assertNotIn("stot_cash_in_fnc_act", first)
        self.assertNotIn("free_cashflow", first)

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertIsNone(fake.last_params.period)
        self.assertIsNone(fake.last_params.report_type)
        self.assertIsNone(fake.last_params.start_date)
        self.assertIsNone(fake.last_params.end_date)

    def test_period_report_type与公告日区间透传到client(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "period": "20250930",
                "report_type": "2",
                "start_date": "20260101",
                "end_date": "20261231",
            },
        )

        self.assertEqual(fake.last_params.ts_code, "600519.SH")
        self.assertEqual(fake.last_params.period, "20250930")
        self.assertEqual(fake.last_params.report_type, "2")
        self.assertEqual(fake.last_params.start_date, "20260101")
        self.assertEqual(fake.last_params.end_date, "20261231")

    def test_公告日区间颠倒返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH,
            params={
                "ts_code": "600519.SH",
                "start_date": "20261231",
                "end_date": "20260101",
            },
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("start_date 不能晚于 end_date", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_缺少ts_code返回422(self) -> None:
        # ts_code 是必填 Query 参数，缺省由 FastAPI 直接拦掉，不会打上游
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH)

        self.assertEqual(response.status_code, 422)
        self.assertIsNone(fake.last_params)

    def test_ts_code为空白返回400(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(PATH, params={"ts_code": "   "})

        self.assertEqual(response.status_code, 400)
        self.assertIn("ts_code 不能为空", response.json()["detail"])
        self.assertIsNone(fake.last_params)

    def test_report_type只允许1和2(self) -> None:
        fake = _FakeTuShareClient()
        self._override(fake)

        response = self.client.get(
            PATH, params={"ts_code": "600519.SH", "report_type": "3"}
        )

        self.assertEqual(response.status_code, 400)
        self.assertIn("report_type 只支持 1", response.json()["detail"])
        # 参数不合法时不应该真的打上游
        self.assertIsNone(fake.last_params)

    def test_空表返回空列表而非报错(self) -> None:
        self._override(_FakeTuShareClient(df=pd.DataFrame()))

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 0)
        self.assertEqual(body["data"]["items"], [])
        self.assertFalse(body["data"]["truncated"])

    def test_触及单次上限时标记truncated(self) -> None:
        self._override(
            _FakeTuShareClient(
                df=pd.DataFrame({"ts_code": ["600519.SH"] * 10000})
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 200)
        body = response.json()
        self.assertEqual(body["data"]["total"], 10000)
        self.assertTrue(body["data"]["truncated"])

    def test_tushare报错返回502并透出原因(self) -> None:
        self._override(
            _FakeTuShareClient(
                error=TuShareClientError("tushare 查询现金流量表失败：频次超限")
            )
        )

        response = self.client.get(PATH, params={"ts_code": "600519.SH"})

        self.assertEqual(response.status_code, 502)
        self.assertIn("频次超限", response.json()["detail"])

    def test_schema字段与tushare文档一致(self) -> None:
        # tushare cashflow_vip 文档列出的全部 97 个返回字段
        expected_fields = {
            "ts_code", "ann_date", "f_ann_date", "end_date", "comp_type",
            "report_type", "end_type", "net_profit", "finan_exp",
            "c_fr_sale_sg", "recp_tax_rends", "n_depos_incr_fi",
            "n_incr_loans_cb", "n_inc_borr_oth_fi", "prem_fr_orig_contr",
            "n_incr_insured_dep", "n_reinsur_prem", "n_incr_disp_tfa",
            "ifc_cash_incr", "n_incr_disp_faas", "n_incr_loans_oth_bank",
            "n_cap_incr_repur", "c_fr_oth_operate_a", "c_inf_fr_operate_a",
            "c_paid_goods_s", "c_paid_to_for_empl", "c_paid_for_taxes",
            "n_incr_clt_loan_adv", "n_incr_dep_cbob", "c_pay_claims_orig_inco",
            "pay_handling_chrg", "pay_comm_insur_plcy", "oth_cash_pay_oper_act",
            "st_cash_out_act", "n_cashflow_act", "oth_recp_ral_inv_act",
            "c_disp_withdrwl_invest", "c_recp_return_invest",
            "n_recp_disp_fiolta", "n_recp_disp_sobu", "stot_inflows_inv_act",
            "c_pay_acq_const_fiolta", "c_paid_invest", "n_disp_subs_oth_biz",
            "oth_pay_ral_inv_act", "n_incr_pledge_loan", "stot_out_inv_act",
            "n_cashflow_inv_act", "c_recp_borrow", "proc_issue_bonds",
            "oth_cash_recp_ral_fnc_act", "stot_cash_in_fnc_act",
            "free_cashflow", "c_prepay_amt_borr", "c_pay_dist_dpcp_int_exp",
            "incl_dvd_profit_paid_sc_ms", "oth_cashpay_ral_fnc_act",
            "stot_cashout_fnc_act", "n_cash_flows_fnc_act", "eff_fx_flu_cash",
            "n_incr_cash_cash_equ", "c_cash_equ_beg_period",
            "c_cash_equ_end_period", "c_recp_cap_contrib",
            "incl_cash_rec_saims", "uncon_invest_loss", "prov_depr_assets",
            "depr_fa_coga_dpba", "amort_intang_assets", "lt_amort_deferred_exp",
            "decr_deferred_exp", "incr_acc_exp", "loss_disp_fiolta",
            "loss_scr_fa", "loss_fv_chg", "invest_loss",
            "decr_def_inc_tax_assets", "incr_def_inc_tax_liab",
            "decr_inventories", "decr_oper_payable", "incr_oper_payable",
            "others", "im_net_cashflow_oper_act", "conv_debt_into_cap",
            "conv_copbonds_due_within_1y", "fa_fnc_leases",
            "im_n_incr_cash_equ", "net_dism_capital_add", "net_cash_rece_sec",
            "credit_impa_loss", "use_right_asset_dep", "oth_loss_asset",
            "end_bal_cash", "beg_bal_cash", "end_bal_cash_equ",
            "beg_bal_cash_equ", "update_flag",
        }
        self.assertEqual(set(CashflowItem.model_fields.keys()), expected_fields)
        self.assertEqual(len(expected_fields), 97)


if __name__ == "__main__":
    unittest.main()
