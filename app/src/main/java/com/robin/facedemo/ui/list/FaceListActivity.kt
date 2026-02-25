package com.robin.facedemo.ui.list

import android.graphics.BitmapFactory
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.robin.facedemo.R
import com.robin.facedemo.domain.model.Face

class FaceListActivity : AppCompatActivity() {

    private lateinit var recyclerView: RecyclerView
    private lateinit var tvEmpty: TextView
    private lateinit var adapter: FaceAdapter
    
    private val viewModel: FaceListViewModel by viewModels()

    private val getContent = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        uri?.let {
            viewModel.detectFace(it)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_face_list)

        // Status bar logic
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
            window.insetsController?.setSystemBarsAppearance(
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS,
                android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            )
        } else if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.M) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        recyclerView = findViewById(R.id.recyclerView)
        tvEmpty = findViewById(R.id.tvEmpty)
        
        findViewById<View>(R.id.btnImport).setOnClickListener {
            getContent.launch("image/*")
        }
        
        findViewById<View>(R.id.btnDeleteSelected).setOnClickListener {
            val selected = adapter.getSelectedFaces()
            if (selected.isEmpty()) {
                Toast.makeText(this, "请先选择要删除的人脸", Toast.LENGTH_SHORT).show()
            } else {
                MaterialAlertDialogBuilder(this)
                    .setTitle("删除人脸")
                    .setMessage("确定删除选中的 ${selected.size} 条人脸数据？")
                    .setPositiveButton("删除") { _, _ ->
                        viewModel.deleteFaces(selected)
                        adapter.clearSelection()
                    }
                    .setNegativeButton("取消", null)
                    .show()
            }
        }
        
        recyclerView.layoutManager = LinearLayoutManager(this)
        adapter = FaceAdapter()
        recyclerView.adapter = adapter

        // Observe ViewModel
        viewModel.faces.observe(this) { faces ->
            if (faces.isEmpty()) {
                tvEmpty.visibility = View.VISIBLE
                recyclerView.visibility = View.GONE
            } else {
                tvEmpty.visibility = View.GONE
                recyclerView.visibility = View.VISIBLE
                adapter.setData(faces)
            }
        }
        
        viewModel.status.observe(this) { status ->
            if (!status.isNullOrEmpty()) {
                Toast.makeText(this, status, Toast.LENGTH_SHORT).show()
            }
        }
        
        viewModel.detectedFace.observe(this) { bitmap ->
            if (bitmap != null) {
                showNameInputDialog(bitmap)
                viewModel.clearDetectedFace()
            }
        }

        viewModel.loadFaces()
    }
    
    private fun showNameInputDialog(faceBitmap: android.graphics.Bitmap) {
        val input = EditText(this)
        input.hint = "请输入姓名"
        
        MaterialAlertDialogBuilder(this)
            .setTitle("保存人脸")
            .setMessage("检测到人脸，请输入姓名保存")
            .setView(input)
            .setPositiveButton("保存") { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty()) {
                    viewModel.addFace(faceBitmap, name)
                }
            }
            .setNegativeButton("取消", null)
            .show()
    }

    class FaceAdapter : RecyclerView.Adapter<FaceAdapter.ViewHolder>() {
        private val list = ArrayList<Face>()
        private val selectedIds = LinkedHashSet<String>()

        fun setData(newList: List<Face>) {
            list.clear()
            list.addAll(newList)
            val currentIds = list.map { it.id }.toSet()
            selectedIds.retainAll(currentIds)
            notifyDataSetChanged()
        }

        fun getSelectedFaces(): List<Face> {
            return list.filter { selectedIds.contains(it.id) }
        }

        fun clearSelection() {
            selectedIds.clear()
            notifyDataSetChanged()
        }

        override fun getItemCount(): Int = list.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
            val view = LayoutInflater.from(parent.context).inflate(R.layout.item_face, parent, false)
            return ViewHolder(view)
        }

        override fun onBindViewHolder(holder: ViewHolder, position: Int) {
            val item = list[position]
            holder.tvName.text = item.name
            holder.tvLabel.text = "Label: ${item.label}"
            
            val bitmap = BitmapFactory.decodeFile(item.imagePath)
            holder.ivFace.setImageBitmap(bitmap)

            holder.cbSelect.setOnCheckedChangeListener(null)
            holder.cbSelect.isChecked = selectedIds.contains(item.id)

            holder.cbSelect.setOnCheckedChangeListener { _, isChecked ->
                if (isChecked) {
                    selectedIds.add(item.id)
                } else {
                    selectedIds.remove(item.id)
                }
            }

            holder.itemView.setOnClickListener {
                val newChecked = !holder.cbSelect.isChecked
                holder.cbSelect.isChecked = newChecked
            }
        }

        class ViewHolder(view: View) : RecyclerView.ViewHolder(view) {
            val ivFace: ImageView = view.findViewById(R.id.ivFace)
            val tvName: TextView = view.findViewById(R.id.tvName)
            val tvLabel: TextView = view.findViewById(R.id.tvLabel)
            val cbSelect: CheckBox = view.findViewById(R.id.cbSelect)
        }
    }
}
